#!/usr/bin/env python3
"""Excel review/commit acceptance on an explicitly isolated loopback FCMS fixture."""
import argparse,json,os,re
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright,expect

parser=argparse.ArgumentParser()
parser.add_argument('--base-url',required=True)
parser.add_argument('--fixtures',default='.verification/client-annotations/xlsx-fixtures')
parser.add_argument('--output',default='.verification/client-excel-browser')
parser.add_argument('--commit',action='store_true')
args=parser.parse_args()
base=args.base_url.rstrip('/')
assert urlparse(base).hostname in ('127.0.0.1','localhost')
output=Path(args.output);output.mkdir(parents=True,exist_ok=True)
checks=[];errors=[]
with sync_playwright() as p:
    browser=p.chromium.launch(headless=True)
    page=browser.new_page(viewport={'width':1440,'height':1000})
    page.on('pageerror',lambda error:errors.append(str(error)))
    page.goto(base+'/login')
    page.locator('[name=email]').fill(os.environ['FCMS_UI_EMAIL'])
    page.locator('[name=password]').fill(os.environ['FCMS_UI_PASSWORD'])
    page.locator('button[type=submit]').click();page.wait_for_url(re.compile(r'.*/(?:overview|admin/users)$'))
    for category in ('saccos','amcos','unions','microfinance','others'):
        route='/clients/'+category
        for language in ('en','sw'):
            page.goto(base+route+'/import?lang='+language);page.wait_for_load_state('networkidle')
            expect(page.locator('form[data-excel-import]')).to_be_visible()
            expect(page.locator('a[download]')).to_have_attribute('href',re.compile(r'/template.xlsx$'))
            for width in (320,375,768,1024,1440,2560):
                page.set_viewport_size({'width':width,'height':1000})
                assert page.evaluate('document.documentElement.scrollWidth<=innerWidth+1')
                checks.append({'category':category,'language':language,'width':width})
            file=page.locator('#importFile')
            file.set_input_files({'name':'invalid.csv','mimeType':'text/csv','buffer':b'not an Excel workbook'})
            page.locator('form[data-excel-import] button[type=submit]').click()
            expect(file.locator('..').locator('.fcms-error')).to_be_visible()
            expect(file).to_have_attribute('aria-invalid','true')
            assert file.evaluate('(e)=>e.files[0].name')=='invalid.csv'
            file.set_input_files(str(Path(args.fixtures)/f'{category}.xlsx'))
            page.locator('form[data-excel-import] button[type=submit]').click()
            page.wait_for_url(re.compile(re.escape(base+route+'/import/')+r'[0-9a-f-]{36}(?:\?.*)?$'))
            expect(page.locator('tbody')).to_contain_text('475.13')
            if args.commit:
                page.locator('form[action$="/commit"] button.btn-launch').click()
                page.wait_for_url(re.compile(re.escape(base+route)+r'\?.*_notice='))
                expect(page.locator('[data-resource-notice]')).to_be_visible()
            else:
                page.locator('button[formaction$="/discard"]').click()
                expect(page.locator('form[action$="/commit"]')).to_have_count(0)
    assert not errors,errors
    browser.close()
(output/'results.json').write_text(json.dumps({'checks':checks,'errors':errors},indent=2),encoding='utf-8')
print(json.dumps({'checks':len(checks),'errors':len(errors)}))
