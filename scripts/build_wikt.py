"""Extrai os verbetes em português do Wikcionário para o TSV lido por build_dic.py.

Entrada: raw-wiktextract-data.jsonl.gz da edição em português (https://kaikki.org/ptwiktionary/).
Saída: TSV gzip "palavra<TAB>definição em HTML", uma linha por classe gramatical (sem as
entradas de flexão, como "casas" e "correram"):
  <i>Substantivo, masculino</i><br>1. construção que serve de moradia<br>2. …

Uso: python3 build_wikt.py raw-wiktextract-data.jsonl.gz wikcionario.tsv.gz
"""
import gzip, html, json, sys

src, dst = sys.argv[1], sys.argv[2]
MAX_SENSES = 8      # o resto raramente acrescenta e só aumenta o APK
MAX_GLOSS = 400     # caracteres por acepção

GENDER = {"masculine": "masculino", "feminine": "feminino"}


def clean(s):
    return html.escape(" ".join(s.split()))


def definition(entry):
    senses = []
    for sense in entry.get("senses", []):
        glosses = [g for g in sense.get("glosses", []) if g.strip()]
        if not glosses:
            continue
        text = clean("; ".join(glosses))[:MAX_GLOSS]
        tags = [t for t in sense.get("raw_tags", []) if t.strip()]
        if tags:  # "(História)", "(figurado)" etc., como no Dicionário Aberto
            text = "(" + clean(", ".join(tags)) + ") " + text
        if text not in senses:
            senses.append(text)
        if len(senses) == MAX_SENSES:
            break
    if not senses:
        return None
    head = [entry.get("pos_title") or ""] + [GENDER[t] for t in entry.get("tags", []) if t in GENDER]
    head = ", ".join(h for h in head if h)
    body = senses[0] if len(senses) == 1 else "<br>".join(f"{i}. {s}" for i, s in enumerate(senses, 1))
    return (f"<i>{clean(head)}</i><br>" if head else "") + body


rows = seen = 0
with gzip.open(src, "rt", encoding="utf-8") as f, gzip.open(dst, "wt", encoding="utf-8", newline="\n") as out:
    for line in f:
        e = json.loads(line)
        if e.get("lang_code") != "pt":
            continue
        seen += 1
        # "plural de casa", "verbo casar"...: o lematizador do app já leva à palavra base, e
        # essas entradas tomariam o lugar da definição dela
        if (e.get("pos_title") or "").startswith("Forma"):
            continue
        word = " ".join(e.get("word", "").split())
        d = definition(e)
        if not word or not d or "\t" in word:
            continue
        out.write(word + "\t" + d.replace("\t", " ") + "\n")
        rows += 1
print(seen, "entradas em português,", rows, "com definição")
