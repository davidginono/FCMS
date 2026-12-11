import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {JSDOM} from 'jsdom';

const enhancer = readFileSync('src/main/resources/static/js/select-enhancer.js', 'utf8');

test('eligible types support search and multiple selections while posting the registered IDs', async t => {
    const dom = new JSDOM(`<body data-shell-select="Select an option" data-select-search="Search">
        <form><label for="typeIds">Eligible client types</label>
        <select id="typeIds" name="typeIds" required multiple data-multiselect="true" data-searchable="true">
            <option value="12" selected>Existing type</option>
            <option value="39">Newly registered type</option>
            <option value="44" disabled>Retired type</option>
        </select>
        <select id="native" multiple><option>Native list</option></select>
        <select id="single"><option>First</option><option>Second</option></select></form></body>`,
        {runScripts: 'outside-only', pretendToBeVisual: true});
    const {window} = dom;
    const {document} = window;
    t.after(() => window.close());
    window.WorkspaceNavigation = {onReady: callback => callback()};
    window.HTMLElement.prototype.scrollIntoView = () => {};
    window.eval(enhancer);
    const select = document.getElementById('typeIds');
    const trigger = select.nextElementSibling;
    const list = document.getElementById(trigger.getAttribute('aria-controls'));
    const search = list.parentElement.querySelector('input');
    const values = () => new window.FormData(select.form).getAll('typeIds');
    const option = index => list.querySelector('[data-option-index="' + index + '"]');
    const key = (el, key) => el.dispatchEvent(new window.KeyboardEvent('keydown', {key, bubbles: true}));
    const filter = query => {
        search.value = query;
        search.dispatchEvent(new window.Event('input', {bubbles: true}));
    };

    assert.equal(list.getAttribute('aria-multiselectable'), 'true');
    assert.equal(trigger.getAttribute('aria-label'), 'Eligible client types');
    assert.equal(trigger.textContent, 'Existing type');
    assert.deepEqual(values(), ['12']);
    assert.equal(document.getElementById('native').closest('.neo-select'), null);

    key(trigger, 'ArrowDown');
    await new Promise(resolve => window.requestAnimationFrame(resolve));
    assert.equal(document.activeElement, search);
    assert.equal(option(2).disabled, true);
    filter('newly');
    assert.equal(list.querySelectorAll('[role=option]').length, 1);
    key(search, 'ArrowDown');
    assert.equal(document.activeElement, option(1));
    option(1).click();
    assert.equal(document.activeElement, option(1));
    assert.equal(trigger.getAttribute('aria-expanded'), 'true');
    assert.equal(option(1).getAttribute('aria-selected'), 'true');
    assert.equal(trigger.textContent, 'Existing type, Newly registered type');
    assert.deepEqual(values(), ['12', '39']);
    key(option(1), 'Escape');
    assert.equal(trigger.getAttribute('aria-expanded'), 'false');
    assert.equal(document.activeElement, trigger);

    trigger.click();
    assert.equal(search.value, '');
    option(0).click();
    assert.deepEqual(values(), ['39']);
    option(1).click();
    assert.equal(trigger.textContent, 'Select an option');
    assert.equal(select.validity.valueMissing, true);
    select.form.reset();
    await Promise.resolve();
    assert.equal(trigger.textContent, 'Existing type');
    assert.deepEqual(values(), ['12']);

    const single = document.getElementById('single');
    const singleTrigger = single.nextElementSibling;
    singleTrigger.click();
    assert.equal(trigger.getAttribute('aria-expanded'), 'false');
    document.getElementById(singleTrigger.getAttribute('aria-controls')).querySelector('[data-option-index="1"]').click();
    assert.equal(single.value, 'Second');
    assert.equal(singleTrigger.getAttribute('aria-expanded'), 'false');
});
