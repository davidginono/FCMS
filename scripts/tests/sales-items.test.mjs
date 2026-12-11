import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const source = await readFile(new URL('../../src/main/resources/static/js/form-ux.js', import.meta.url), 'utf8');

test('sales items add and remove in place with stable controls and bounded indexed fields', t => {
    const dom = new JSDOM(`
        <form method="post" class="fcms-form">
            <input name="clientName" value="Synthetic client">
            <select data-form-currency name="currency"><option>TZS</option><option>USD</option></select>
            <section data-sales-items>
                <div data-sales-rows><fieldset>
                    <legend>Item <span data-sales-row-number>1</span></legend>
                    <label for="item-description-0">Description</label>
                    <textarea id="item-description-0" name="items[0].description">Retained</textarea>
                    <label for="item-amount-0">Amount (<span data-form-currency-label>TZS</span>)</label>
                    <input id="item-amount-0" name="items[0].amount" type="number" value="10">
                    <button type="submit" name="removeItem" value="0" hidden>Remove <span data-sales-row-number>1</span></button>
                </fieldset></div>
                <button type="submit" name="addItem">Add item</button>
            </section>
        </form>
        <div id="fcms-discard-modal" hidden><div role="dialog"><button data-fcms-discard>Discard</button></div></div>`,
        {url: 'http://localhost/', runScripts: 'outside-only'});
    const {window} = dom;
    t.after(() => window.close());
    const document = window.document;
    const form = document.querySelector('form');
    let submissions = 0;
    form.addEventListener('submit', event => { submissions++; event.preventDefault(); });
    window.eval(source);
    const list = form.querySelector('[data-sales-rows]');
    const add = form.querySelector('[name=addItem]');
    const original = list.querySelector('textarea');
    add.click();
    const next = list.lastElementChild.querySelector('textarea');
    assert.equal(document.activeElement, next);
    assert.equal(list.firstElementChild.querySelector('textarea'), original);
    assert.equal(original.value, 'Retained');
    assert.equal(next.value, '');
    next.value = 'Live second line';
    list.firstElementChild.querySelector('[name=removeItem]').click();
    assert.equal(next.name, 'items[0].description');
    assert.equal(next.value, 'Live second line');
    assert.equal(next.labels[0].htmlFor, next.id);
    const currency = form.querySelector('[name=currency]');
    currency.value = 'USD';
    currency.dispatchEvent(new window.Event('change'));
    for (let index = 0; index < 50; index++) add.click();
    assert.equal(list.children.length, 50);
    assert.equal(add.disabled, true);
    assert.equal(new Set(Array.from(list.querySelectorAll('[id]'), node => node.id)).size, 100);
    assert.ok(Array.from(list.querySelectorAll('[data-form-currency-label]')).every(node => node.textContent === 'USD'));
    assert.equal(form.elements.clientName.value, 'Synthetic client');
    assert.equal(submissions, 0);
});
