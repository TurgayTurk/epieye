#!/usr/bin/env python3
"""
EpiEye – Übersetzungen prüfen und erzeugen.

Quelle aller Übersetzungen: uebersetzungen.tsv (eine Zeile pro Text, Spalten de en tr es it fr sk ar,
getrennt durch TAB). Der deutsche Text ist der Schlüssel – genau so, wie er im Code in T("…"),
TIn(sprache, "…") oder N("…") steht. Platzhalter {0}, {1} … müssen in jeder Sprache vorkommen.

Aufruf (im Projektordner):
    python tools/i18n/i18n.py            # prüfen + UeXx.kt für Uhr und Handy neu schreiben
    python tools/i18n/i18n.py --pruefen  # nur prüfen (fehlende/überflüssige Texte, Platzhalter)
    python tools/i18n/i18n.py --neu      # neue Texte aus dem Code als leere Zeilen anhängen
"""
import os, re, sys

HIER = os.path.dirname(os.path.abspath(__file__))
PROJEKT = os.path.abspath(os.path.join(HIER, '..', '..'))
TSV = os.path.join(HIER, 'uebersetzungen.tsv')
MODULE = {
    'presentation': os.path.join(PROJEKT, 'app/src/main/java/com/example/epiwatch/presentation'),
    'mobile': os.path.join(PROJEKT, 'mobile/src/main/java/com/example/epiwatch/mobile'),
}
MUSTER = re.compile(r'(?<![A-Za-z0-9_.])(?:T\(|N\(|TIn\([^,]+?,)\s*"((?:[^"\\]|\\.)*)"')
PLATZHALTER = re.compile(r'\{\d\}')


def entschluesseln(s):
    return s.replace('\\"', '"').replace('\\n', '\n').replace('\\$', '$').replace('\\\\', '\\')


def schluessel(ordner):
    """Alle Texte aus T/TIn/N mit Text-Literal → {text: "Datei:Zeile"}"""
    k = {}
    for wurzel, _, dateien in os.walk(ordner):
        for d in sorted(dateien):
            if not d.endswith('.kt') or re.fullmatch(r'Ue[A-Z][a-z]\.kt', d):
                continue
            for nr, zeile in enumerate(open(os.path.join(wurzel, d), encoding='utf-8'), 1):
                for m in MUSTER.finditer(zeile):
                    k.setdefault(entschluesseln(m.group(1)), f'{d}:{nr}')
    return k


def tsv_laden():
    zeilen = open(TSV, encoding='utf-8').read().split('\n')
    kopf = zeilen[0].split('\t')
    daten = {}
    for z in zeilen[1:]:
        if not z.strip():
            continue
        teile = z.split('\t')
        teile += [''] * (len(kopf) - len(teile))
        daten[teile[0]] = dict(zip(kopf[1:], teile[1:]))
    return kopf[1:], daten


def kt(s):
    return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$').replace('\n', '\\n') + '"'


def main():
    sprachen, daten = tsv_laden()
    alle = {}
    je_modul = {}
    for paket, ordner in MODULE.items():
        je_modul[paket] = schluessel(ordner)
        for a, b in je_modul[paket].items():
            alle.setdefault(a, b)

    if '--neu' in sys.argv:
        neu = [k for k in alle if k not in daten]
        with open(TSV, 'a', encoding='utf-8') as f:
            for k in neu:
                f.write('\t'.join([k] + [''] * len(sprachen)) + '\n')
        print(f'{len(neu)} neue Texte angehängt – jetzt übersetzen.')
        return 0

    fehler = 0
    for k, wo in alle.items():
        if k not in daten:
            print(f'FEHLT in der Tabelle: {k!r} ({wo})'); fehler += 1
            continue
        for sp in sprachen:
            t = daten[k].get(sp, '')
            if not t.strip():
                print(f'NICHT ÜBERSETZT [{sp}]: {k!r} ({wo})'); fehler += 1
            elif sorted(PLATZHALTER.findall(k)) != sorted(PLATZHALTER.findall(t)):
                print(f'PLATZHALTER [{sp}]: {k!r} → {t!r}'); fehler += 1
    for k in daten:
        if k not in alle:
            print(f'Hinweis: nicht mehr benutzt: {k!r}')
    print(f'{len(alle)} Texte, {len(sprachen)} Sprachen, {fehler} Fehler')
    if fehler or '--pruefen' in sys.argv:
        return 1 if fehler else 0

    for paket, ordner in MODULE.items():
        for sp in sprachen:
            z = [f'package com.example.epiwatch.{paket}', '',
                 f'// Automatisch erzeugt von tools/i18n/i18n.py – nicht von Hand ändern. Sprache: {sp}', '',
                 f'internal val UE_{sp.upper()}: Map<String, String> by lazy {{', '    hashMapOf(']
            for k in sorted(je_modul[paket]):
                z.append(f'        {kt(k)} to {kt(daten[k][sp])},')
            z += ['    )', '}', '']
            open(os.path.join(ordner, f'Ue{sp.capitalize()}.kt'), 'w', encoding='utf-8', newline='\n').write('\n'.join(z))
    print('UeXx.kt für Uhr und Handy geschrieben.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
