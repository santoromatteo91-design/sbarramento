#!/usr/bin/env python3
"""Cerca un testo nella schermata salvata da "uiautomator dump".

uso: trova.py FILE.xml TESTO [INDICE | conta | elenco]
Stampa "x y" (centro dell'elemento) oppure, con "conta", quante volte compare.
"""
import re
import sys
import xml.etree.ElementTree as ET


def main():
    percorso, testo = sys.argv[1], sys.argv[2].strip().lower()
    modo = sys.argv[3] if len(sys.argv) > 3 else "0"
    nodi = list(ET.parse(percorso).iter("node"))

    if modo == "elenco":
        for n in nodi:
            t = (n.get("text") or "").strip()
            d = (n.get("content-desc") or "").strip()
            if t or d:
                print(f"{n.get('bounds')}  {t or d}")
        return 0

    def valori(n):
        return ((n.get("text") or "").strip().lower(), (n.get("content-desc") or "").strip().lower())

    trovati = [n for n in nodi if testo in valori(n)]
    if not trovati:
        trovati = [n for n in nodi if any(testo in v for v in valori(n) if v)]
    if modo == "conta":
        print(len(trovati))
        return 0
    indice = int(modo)
    if indice >= len(trovati):
        return 1
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", trovati[indice].get("bounds")))
    print((x1 + x2) // 2, (y1 + y2) // 2)
    return 0


if __name__ == "__main__":
    sys.exit(main())
