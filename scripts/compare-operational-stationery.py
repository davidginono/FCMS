#!/usr/bin/env python3
"""Compare isolated original PHP presentation fixtures with the Spring renderer.

Requires PyMuPDF and numpy. First run OperationalReportPdfTests and the isolated
reference-operational-exports.php harness for TASK and EXPENSE (see documentation).
"""
import argparse
import json
from pathlib import Path
import fitz
import numpy as np

parser = argparse.ArgumentParser()
parser.add_argument('--directory', default='.verification/operational-exports')
parser.add_argument('--cases', nargs='+', default=['TASK','EXPENSE'])
parser.add_argument('--all-pages', action='store_true', help='Compare every continuation page as well as the first')
args = parser.parse_args()
root = Path(args.directory)
report = {}
for kind in args.cases:
    with fitz.open(root / ('original-' + kind + '.pdf')) as original, fitz.open(root / ('spring-original-' + kind + '.pdf')) as spring:
        assert len(original) == len(spring)
        if not args.all_pages:
            assert len(original) == 1
        def spans(page):
            return [(s['text'], s['font'], s['size'], s['origin'])
                    for block in page.get_text('dict')['blocks'] if 'lines' in block
                    for line in block['lines'] for s in line['spans']]
        def characters(page):
            return [(char['c'], span['font'], span['size'], char['origin'], char['bbox'])
                    for block in page.get_text('rawdict')['blocks'] if 'lines' in block
                    for line in block['lines'] for span in line['spans']
                    for char in span['chars']]
        source = [span for page in original for span in spans(page)]
        current = [span for page in spring for span in spans(page)]
        source_chars = [char for page in original for char in characters(page)]
        current_chars = [char for page in spring for char in characters(page)]
        # The old expense script placed its footer at Y=0, overwriting the title.
        # Its corrected bottom footer is an explicit adaptation outside this body comparison.
        if kind == 'EXPENSE':
            current = current[:len(source)]
            current_chars = current_chars[:len(source_chars)]
        deltas = [(a, b) for a, b in zip(source, current) if a != b]
        assert len(source) == len(current) and not deltas, (kind, deltas)
        character_deltas = [(a, b) for a, b in zip(source_chars, current_chars) if a != b]
        assert len(source_chars) == len(current_chars) and not character_deltas, (kind, character_deltas)
        page_equal = []
        for original_page, spring_page in zip(original, spring):
            a, b = [page.get_pixmap(matrix=fitz.Matrix(1.5, 1.5), alpha=False) for page in [original_page, spring_page]]
            x = np.frombuffer(a.samples, dtype=np.uint8).reshape(a.height, a.width, 3)
            y = np.frombuffer(b.samples, dtype=np.uint8).reshape(b.height, b.width, 3)
            if kind == 'EXPENSE':
                x, y = x[:-85], y[:-85]
            page_equal.append(np.array_equal(x, y))
        equal = all(page_equal)
        report[kind] = {'pages': len(original), 'text_font_position_deltas': len(deltas),
                        'character_geometry_deltas': len(character_deltas), 'pixels_equal': equal,
                        'pixel_equality_percent': 100.0 if equal else None,
                        'footer_correction_excluded': kind == 'EXPENSE'}
        assert equal, report[kind]
(root / 'comparison.json').write_text(json.dumps(report, indent=2))
print(json.dumps(report, indent=2))
