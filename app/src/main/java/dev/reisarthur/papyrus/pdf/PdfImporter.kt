package dev.reisarthur.papyrus.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import dev.reisarthur.papyrus.data.Locator
import dev.reisarthur.papyrus.data.TocEntry
import dev.reisarthur.papyrus.library.ImportResult
import dev.reisarthur.papyrus.library.TocIO
import dev.reisarthur.papyrus.library.saveCover
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Importa um PDF: gera a capa (PdfRenderer), extrai o texto com a posição de cada letra
 * (pdfbox) e lê o sumário (outline). A renderização no leitor continua sendo nativa.
 */
/** [displayName]: nome do arquivo original (o [pdfFile] é uma cópia temporária com outro nome). */
class PdfImporter(private val pdfFile: File, private val outDir: File, private val displayName: String) {

    companion object {
        /** Muda quando o formato dos dados do PDF muda; livros sem ela são reimportados uma vez. */
        const val FORMAT_MARKER = "pdf.v5" // v5: espaços do próprio PDF também passam por resolveLine
        /**
         * Livros importados sem texto antes da extração ficar mais tolerante a falhas não têm esta
         * marca: são reimportados uma vez para tentar recuperar a seleção, as notas e a busca.
         */
        const val TEXT_RETRY_MARKER = "pdf.textretry2"
        /** Motivo da falha ao extrair o texto (só existe quando falhou). */
        const val ERROR_FILE = "import_error.txt"

        /** Grava a 1ª página como capa em [out]; devolve o número de páginas. */
        fun renderCover(fd: ParcelFileDescriptor, out: File): Int = PdfRenderer(fd).use { renderer ->
            renderer.openPage(0).use { page ->
                val w = 420
                val h = (w * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                saveCover(bmp, out)
                bmp.recycle()
            }
            renderer.pageCount
        }
    }

    /**
     * [onProgress] recebe (feito, total): páginas processadas e total de páginas.
     * [parallelism]: quantas threads dividem as páginas deste PDF (cada uma abre o documento
     * por conta própria, porque o pdfbox não pode ser usado por duas threads ao mesmo tempo).
     */
    fun import(onProgress: (Int, Int) -> Unit, parallelism: Int = 1): ImportResult {
        val pageCount = renderCover()
        // título = nome do arquivo: o título interno de PDFs costuma ser lixo ("Microsoft Word - doc1")
        val title = displayName.substringBeforeLast('.')
        val errorFile = File(outDir, ERROR_FILE)
        errorFile.delete()
        val author = runCatching { extractText(pageCount, parallelism, onProgress) }.getOrElse { error ->
            android.util.Log.e("papyrus", "Sem texto extraído de $displayName", error)
            // o motivo fica gravado: o leitor mostra quando o PDF abre sem texto
            errorFile.writeText(error.stackTraceToString())
            // PDF escaneado/protegido: o livro abre, só sem recursos de texto.
            File(outDir, "text2.dat").delete()
            File(outDir, "text2.idx").delete()
            ""
        }
        // marca de versão gravada SEMPRE (mesmo se o pdfbox falhou): impede reimportar em ciclo
        File(outDir, FORMAT_MARKER).writeText("ok")
        File(outDir, TEXT_RETRY_MARKER).writeText("ok")
        return ImportResult(title, author, pageCount)
    }

    /**
     * Extrai sumário, texto (com a posição de cada letra) e fotos para [outDir]. Lança exceção se
     * o texto não puder ser extraído. Devolve o autor ("" se não houver).
     */
    internal fun extractText(pageCount: Int, parallelism: Int, onProgress: (Int, Int) -> Unit): String {
        var author = ""
        load().use { doc ->
            // autor e sumário são extras: um sumário malformado não pode custar o texto do livro
            runCatching { doc.documentInformation?.author?.takeIf { it.isNotBlank() }?.let { author = it.trim() } }
            runCatching { TocIO.save(File(outDir, "toc.json"), readOutline(doc)) }
        }
        val done = AtomicInteger()
        val report = { units: Int -> onProgress(done.addAndGet(units), pageCount) }
        // blocos contíguos de páginas, um por thread; cada um devolve suas páginas já codificadas
        val ranges = splitRanges(pageCount, parallelism.coerceIn(1, maxOf(1, pageCount / 8)))
        val chunks = runCatching { extract(ranges, report) }.getOrElse { error ->
            if (ranges.size == 1) throw error
            // se algo falhar em paralelo (memória, fonte rara), tenta de novo com uma thread só:
            // perder o texto do livro (seleção, notas, busca) é pior que demorar um pouco mais
            android.util.Log.w("papyrus", "Extração paralela falhou; repetindo em sequência", error)
            done.set(0)
            extract(listOf(0 until pageCount), report)
        }
        PdfTextStore.Writer(PdfTextStore(outDir)).use { writer ->
            chunks.forEach { c -> c.pages.forEach(writer::writeEncoded) }
        }
        // onde ficam as fotos de cada página (não invertem no tema escuro)
        PdfFigures.save(outDir, chunks.flatMap { it.figures })
        return author
    }

    /** Processa os blocos de páginas: o primeiro na thread atual, os outros em threads extras. */
    private fun extract(ranges: List<IntRange>, report: (Int) -> Unit): List<Chunk> {
        if (ranges.size == 1) return listOf(processRange(ranges[0], report))
        val pool = Executors.newFixedThreadPool(ranges.size - 1)
        try {
            val others = ranges.drop(1).map { r -> pool.submit(Callable { processRange(r, report) }) }
            return listOf(processRange(ranges[0], report)) + others.map { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    /** Memória até 16 MB por documento aberto; o resto vai para arquivo temporário. */
    private fun load() = PDDocument.load(pdfFile, MemoryUsageSetting.setupMixed(16L shl 20))

    private class Chunk(val pages: List<ByteArray>, val figures: List<PdfFigures.Page>)

    /** Extrai texto e fotos das páginas [range] (índices a partir de 0) com um documento próprio. */
    private fun processRange(range: IntRange, report: (Int) -> Unit): Chunk = load().use { doc ->
        val pages = ArrayList<ByteArray>(range.count())
        val figures = ArrayList<PdfFigures.Page>(range.count())
        val extractor = TextExtractor(range.first, { text, boxes, images ->
            pages += PdfTextStore.encode(text, boxes)
            figures += if (images.isEmpty()) PdfFigures.Page.EMPTY else PdfFigures.Page(images, images)
        }) { report(1) }
        extractor.setStartPage(range.first + 1) // o pdfbox conta páginas a partir de 1
        extractor.setEndPage(range.last + 1)
        extractor.getText(doc)
        extractor.fillUntil(range.last + 1)
        Chunk(pages, figures)
    }

    private fun splitRanges(count: Int, parts: Int): List<IntRange> {
        if (count <= 0) return listOf(0 until 0)
        val size = (count + parts - 1) / parts
        return (0 until count step size).map { it until minOf(count, it + size) }
    }

    private fun renderCover(): Int =
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { renderCover(it, File(outDir, "cover.jpg")) }

    private fun readOutline(doc: PDDocument): List<TocEntry> {
        val out = ArrayList<TocEntry>()
        fun walk(node: PDOutlineNode, level: Int) {
            for (item in node.children()) {
                val page = runCatching { item.findDestinationPage(doc) }.getOrNull()
                val index = page?.let { doc.pages.indexOf(it) } ?: -1
                if (index >= 0) out.add(TocEntry(item.title ?: "", level, Locator(index, 0)))
                if (level < 4) walk(item, level + 1)
            }
        }
        doc.documentCatalog.documentOutline?.let { walk(it, 0) }
        return out
    }

    /** Captura cada caractere com sua caixa, página por página. */
    private class TextExtractor(
        firstPage: Int,
        private val sink: (String, FloatArray, List<RectF>) -> Unit,
        private val onPage: () -> Unit,
    ) : PDFTextStripper() {
        private val sb = StringBuilder()
        private var boxes = FloatArray(4096)
        private var pageW = 1f
        private var pageH = 1f
        /** Próxima página a gravar (índice absoluto; páginas sem conteúdo são puladas pelo pdfbox). */
        private var written = firstPage

        /** O pdfbox pediu um espaço antes da próxima letra (ainda provisório: ver [resolveLine]). */
        private var pendingSpace = false
        /** Borda direita da última letra (NaN no começo da linha). */
        private var prevRight = Float.NaN
        /** Espaço provisório da linha: posição no texto, distância até a próxima letra (em "em") e
         *  se veio escrito no PDF (true) ou foi deduzido pelo pdfbox (false). */
        private class LineSpace(val index: Int, val gap: Float, val written: Boolean)
        private val lineSpaces = ArrayList<LineSpace>()
        /** O espaço pendente veio escrito no PDF. */
        private var pendingWritten = false
        /** Distâncias entre letras vizinhas da linha atual (em "em"): o espaçamento normal das letras. */
        private val letterGaps = ArrayList<Float>()

        /** Fotos da página atual; null em página girada (raro: as fotos dela simplesmente invertem). */
        private var images: ArrayList<RectF>? = null
        private var cropLeft = 0f
        private var cropTop = 0f

        override fun startPage(page: PDPage) {
            sb.setLength(0)
            val box = page.cropBox
            val rotated = page.rotation % 180 != 0
            pageW = if (rotated) box.height else box.width
            pageH = if (rotated) box.width else box.height
            cropLeft = box.lowerLeftX
            cropTop = box.upperRightY
            images = if (page.rotation % 360 == 0) ArrayList() else null
            pendingSpace = false; pendingWritten = false; prevRight = Float.NaN; lineSpaces.clear(); letterGaps.clear()
            super.startPage(page)
        }

        /**
         * O extrator de texto já percorre todos os comandos da página: o "Do" (desenhar objeto)
         * de uma imagem é anotado aqui mesmo, sem uma segunda passada pelo PDF.
         */
        override fun processOperator(op: Operator, operands: MutableList<COSBase>) {
            val list = images
            if (list != null && op.name == "Do") {
                val name = operands.firstOrNull() as? COSName
                // isImageXObject só olha o tipo no dicionário. getXObject DECODIFICAVA a imagem
                // inteira (cada foto do livro, só para saber que era foto): lento e, em livros
                // cheios de fotos, estourava a memória e a importação perdia o texto todo
                if (name != null && runCatching { resources?.isImageXObject(name) == true }.getOrDefault(false)) {
                    PdfFigures.imageRect(graphicsState.currentTransformationMatrix, cropLeft, cropTop, pageW, pageH)?.let { list += it }
                }
            }
            super.processOperator(op, operands)
        }

        /**
         * Uma página com conteúdo problemático (fonte quebrada, imagem corrompida) fica sem texto,
         * mas não derruba a extração do livro inteiro. As páginas puladas viram páginas vazias.
         */
        override fun processPage(page: PDPage) {
            try {
                super.processPage(page)
            } catch (e: java.io.IOException) {
                android.util.Log.w("papyrus", "Página ${currentPageNo} sem texto", e)
            } catch (e: RuntimeException) {
                android.util.Log.w("papyrus", "Página ${currentPageNo} sem texto", e)
            }
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            for (p in textPositions) {
                val unicode = (p.unicode ?: continue).replace("\u00AD", "") // hífen opcional: invisível
                if (unicode.isEmpty()) continue
                // Espaço que vem escrito no próprio PDF: alguns livros marcam os pontos de
                // hifenização das palavras com um "espaço" sem largura ("cons ti tuem"). Ele entra
                // como espaço provisório, e o fim da linha decide pela distância real entre as letras.
                if (unicode.isBlank()) {
                    if (sb.isNotEmpty() && sb.last() != '\n') { pendingSpace = true; pendingWritten = true }
                    continue
                }
                val h = p.heightDir.coerceAtLeast(1f)
                val left = p.xDirAdj
                val bottom = p.yDirAdj + h * 0.25f
                val top = p.yDirAdj - h * 1.1f
                val step = p.widthDirAdj / unicode.length
                val em = p.fontSizeInPt.takeIf { it > 0f } ?: h
                if (pendingSpace) {
                    pendingSpace = false
                    addAfterLast(' ')
                    // decidido no fim da linha, comparando com os outros espaços dela
                    if (!prevRight.isNaN()) lineSpaces += LineSpace(sb.length - 1, (left - prevRight) / em, pendingWritten)
                    pendingWritten = false
                } else if (!prevRight.isNaN()) {
                    val gap = (left - prevRight) / em
                    if (gap > -0.5f && gap < 1f) letterGaps += gap
                }
                // ligaduras ("fi") viram vários caracteres dividindo a largura
                for ((k, c) in unicode.withIndex()) {
                    add(c, left + step * k, top, left + step * (k + 1), bottom)
                }
                prevRight = left + p.widthDirAdj
            }
        }

        override fun writeWordSeparator() { if (sb.isNotEmpty()) pendingSpace = true }
        override fun writeLineSeparator() {
            pendingSpace = false
            pendingWritten = false // espaço logo antes da quebra de linha não serve para nada
            resolveLine()
            prevRight = Float.NaN
            addAfterLast('\n')
        }

        /**
         * Tira os espaços falsos da linha que acabou. O pdfbox põe um espaço onde vê uma distância
         * maior que o normal entre letras; em texto com letras espaçadas e justificado (caixas de
         * destaque de livros didáticos) isso acontece no meio das palavras ("cons ti tuem").
         * Um espaço é falso quando:
         * - as letras se encostam ou quase (menos de 0,12 "em" além do espaçamento normal delas);
         * - ou a linha tem dois grupos claros de distâncias (as pequenas e as de palavra, pelo
         *   menos o dobro): as pequenas eram só letras mais afastadas. Esta segunda regra vale só
         *   para os espaços deduzidos pelo pdfbox; os escritos no PDF só saem pela primeira.
         */
        private fun resolveLine() {
            if (lineSpaces.isEmpty()) { letterGaps.clear(); return }
            val letter = letterGaps.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }.coerceAtLeast(0f)
            var cut = letter + 0.12f
            val touching = letter + 0.12f
            val words = lineSpaces.filter { !it.written }.map { it.gap }.filter { it in 0f..1f }.sorted()
            var best = 1f
            var at = -1
            for (k in 0 until words.size - 1) {
                val ratio = words[k + 1] / maxOf(words[k], 0.02f)
                if (ratio > best) { best = ratio; at = k }
            }
            if (at >= 0 && best >= 2f && words[at] < 0.3f) cut = maxOf(cut, (words[at] + words[at + 1]) / 2)
            // remove de trás para frente: os índices dos anteriores não mudam
            for (s in lineSpaces.asReversed()) {
                val limit = if (s.written) touching else cut
                if (s.gap < limit && s.gap > -2f) deleteAt(s.index) // (salto grande para trás = outra coluna: fica)
            }
            lineSpaces.clear()
            letterGaps.clear()
        }

        private fun deleteAt(i: Int) {
            System.arraycopy(boxes, (i + 1) * 4, boxes, i * 4, (sb.length - i - 1) * 4)
            sb.deleteCharAt(i)
        }

        override fun endPage(page: PDPage) {
            pendingSpace = false
            resolveLine()
            super.endPage(page)
            fillUntil(currentPageNo - 1)
            sink(sb.toString(), boxes.copyOf(sb.length * 4), images.orEmpty())
            written++
            onPage()
        }

        /** Grava páginas vazias até a página [count] (exclusiva), mantendo o índice alinhado com o PDF. */
        fun fillUntil(count: Int) {
            while (written < count) {
                sink("", FloatArray(0), emptyList())
                written++
                onPage()
            }
        }

        private fun add(c: Char, l: Float, t: Float, r: Float, b: Float) {
            val i = sb.length
            if ((i + 1) * 4 > boxes.size) boxes = boxes.copyOf(boxes.size * 2)
            boxes[i * 4] = (l / pageW).coerceIn(0f, 1f)
            boxes[i * 4 + 1] = (t / pageH).coerceIn(0f, 1f)
            boxes[i * 4 + 2] = (r / pageW).coerceIn(0f, 1f)
            boxes[i * 4 + 3] = (b / pageH).coerceIn(0f, 1f)
            sb.append(c)
        }

        /** Separadores não têm posição própria: usam uma caixa de largura zero após o último caractere. */
        private fun addAfterLast(c: Char) {
            val i = sb.length
            if (i == 0) {
                add(c, 0f, 0f, 0f, 0f)
                return
            }
            val r = boxes[(i - 1) * 4 + 2] * pageW
            val t = boxes[(i - 1) * 4 + 1] * pageH
            val b = boxes[(i - 1) * 4 + 3] * pageH
            add(c, r, t, r, b)
        }
    }
}
