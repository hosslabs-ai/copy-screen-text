#!/usr/bin/env python3
"""Erzeugt die R-Klassen der mitgelieferten Bibliotheken für den
manuellen Build (build-manual.sh).

Bei einem Gradle-Build erzeugt AGP für jede AAR-Abhängigkeit eine
eigene R-Klasse im Paket der Bibliothek — mit den endgültigen
Ressourcen-IDs des App-Pakets. Der Bibliotheks-Code greift darauf zu
(z. B. com.google.mlkit.nl.translate.R$xml). In der manuellen
Pipeline fehlt das; ohne die Klassen bricht die ML-Kit-Übersetzung
mit NoClassDefFoundError ab. Dieses Skript liest die endgültige
Symboltabelle des aapt2-Link-Laufs (--output-text-symbols) und die
R.txt-Dateien der betroffenen AARs und schreibt passende R.java-
Dateien. Symbole, die im App-Paket gar nicht verlinkt sind (die
Ressourcen der Bibliotheken werden nicht mit übernommen), bekommen
die ID 0 — die Klasse existiert dann, nur der konkrete Verweis läuft
ins Leere, falls so ein Pfad je ausgeführt würde.

Aufruf: gen_library_r.py <symbols.txt> <zielverzeichnis>
        <aar-datei>:<paket> [<aar-datei>:<paket> ...]
"""
import os
import re
import sys
import zipfile

LINE_RE = re.compile(r'^(int\[\]|int)\s+(\S+)\s+(\S+)\s*(.*)$')


def parse_symbols(text):
    """(typ, name) -> Wert-String aus einer R.txt / Symboltabelle."""
    symbols = {}
    for line in text.splitlines():
        line = line.strip()
        m = LINE_RE.match(line)
        if not m:
            continue
        kind, rtype, name, rest = m.groups()
        if kind == 'int[]':
            # Format: int[] styleable Name { 0x.., 0x.. }
            value = rest.strip()
            symbols[(rtype, name)] = value
        else:
            symbols[(rtype, name)] = rest.strip()
    return symbols


def main():
    symbols_path, out_dir = sys.argv[1], sys.argv[2]
    pairs = sys.argv[3:]
    with open(symbols_path, encoding='utf-8') as fh:
        final = parse_symbols(fh.read())

    for pair in pairs:
        aar_path, package = pair.rsplit(':', 1)
        with zipfile.ZipFile(aar_path) as zf:
            try:
                rtxt = zf.read('R.txt').decode('utf-8')
            except KeyError:
                print(f'WARNUNG: {aar_path} hat keine R.txt, übersprungen')
                continue
        wanted = parse_symbols(rtxt)
        by_type = {}
        for (rtype, name), _ in sorted(wanted.items()):
            by_type.setdefault(rtype, []).append(name)

        pkg_path = os.path.join(out_dir, *package.split('.'))
        os.makedirs(pkg_path, exist_ok=True)
        out = [f'package {package};',
               '',
               '/* Automatisch erzeugt von tools/gen_library_r.py — nicht',
               '   von Hand pflegen. IDs stammen aus der Symboltabelle des',
               '   manuellen Builds; nicht verlinkte Bibliotheks-Ressourcen',
               '   stehen auf 0. */',
               'public final class R {',
               '    private R() {}']
        for rtype, names in sorted(by_type.items()):
            out.append(f'    public static final class {rtype} {{')
            for name in names:
                value = final.get((rtype, name))
                if rtype == 'styleable' and value is not None \
                        and value.startswith('{'):
                    out.append(f'        public static final int[] {name} = {value};')
                else:
                    out.append(f'        public static final int {name} = '
                               f'{value if value is not None else "0x0"};')
            out.append('    }')
        out.append('}')
        target = os.path.join(pkg_path, 'R.java')
        with open(target, 'w', encoding='utf-8') as fh:
            fh.write('\n'.join(out) + '\n')
        print(f'R-Klasse erzeugt: {package} ({len(wanted)} Symbole)')


if __name__ == '__main__':
    main()
