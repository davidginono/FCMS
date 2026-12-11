import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const script = await readFile(new URL('../../src/main/resources/static/js/client-print-preview.js', import.meta.url), 'utf8');

function setup(t) {
    const dom = new JSDOM(`<section data-resource-table>
        <a data-client-print href="/clients/amcos/print?search=Current"><span>Print</span></a>
        <div data-client-print-error hidden></div></section>`, {
        url: 'https://fcms.test/clients/amcos?search=Current',
        runScripts: 'outside-only',
    });
    t.after(() => dom.window.close());
    dom.window.eval(script);
    const trigger = dom.window.document.querySelector('a');
    const click = () => trigger.querySelector('span').dispatchEvent(
        new dom.window.MouseEvent('click', {bubbles: true, cancelable: true}));
    return {window: dom.window, trigger, click};
}

test('client Print uses the browser print dialog for the current filtered register', t => {
    const {window, trigger, click} = setup(t);
    assert.equal(click(), false);
    click();
    assert.equal(window.document.querySelectorAll('iframe').length, 1);
    const frame = window.document.querySelector('iframe');
    assert.equal(frame.src, 'https://fcms.test/clients/amcos/print?search=Current');
    const printWindow = new window.EventTarget();
    let prints = 0;
    printWindow.print = () => prints++;
    const content = new window.DOMParser().parseFromString('<body data-client-print-ready></body>', 'text/html');
    Object.defineProperty(frame, 'contentDocument', {value: content});
    Object.defineProperty(frame, 'contentWindow', {value: printWindow});
    frame.dispatchEvent(new window.Event('load'));
    assert.equal(prints, 1);
    assert.equal(window.location.search, '?search=Current');
    printWindow.dispatchEvent(new window.Event('afterprint'));
    assert.equal(window.document.querySelector('iframe'), null);
    assert.equal(window.document.activeElement, trigger);
});

test('a redirected or unauthorized print document produces a register error without printing', t => {
    const {window, click} = setup(t);
    click();
    const frame = window.document.querySelector('iframe');
    const content = new window.DOMParser().parseFromString('<body>Sign in</body>', 'text/html');
    Object.defineProperty(frame, 'contentDocument', {value: content});
    frame.dispatchEvent(new window.Event('load'));
    assert.equal(window.document.querySelector('iframe'), null);
    assert.equal(window.document.querySelector('[data-client-print-error]').hidden, false);
    assert.equal(window.location.search, '?search=Current');
});

test('the print button shows the export limit reported by the server', t => {
    const {window, click} = setup(t);
    click();
    const frame = window.document.querySelector('iframe');
    const content = new window.DOMParser().parseFromString(
        '<p data-client-print-issue>More than 5,000 clients match.</p>', 'text/html');
    Object.defineProperty(frame, 'contentDocument', {value: content});
    frame.dispatchEvent(new window.Event('load'));
    const error = window.document.querySelector('[data-client-print-error]');
    assert.equal(error.hidden, false);
    assert.equal(error.textContent, 'More than 5,000 clients match.');
});
