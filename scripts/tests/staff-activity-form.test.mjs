import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const script = await readFile(new URL('../../src/main/resources/static/js/choice-loader.js', import.meta.url), 'utf8');

test('the enhanced daily activity form submits a coworker once and only for group entries', t => {
    const dom = new JSDOM(`<form>
        <input name="ownerId" value="1">
        <select name="workType"><option>INDIVIDUAL</option><option>GROUP</option></select>
        <noscript data-native-team><select name="participants" multiple></select></noscript>
        <div data-team-picker hidden><select><option value="2">Coworker</option></select>
            <button type="button" data-team-add>Add</button><div data-team-members></div>
        </div>
        </form>`, {runScripts: 'outside-only'});
    t.after(() => dom.window.close());
    const {document, Event, FormData} = dom.window;
    dom.window.WorkspaceNavigation = {onReady: init => init()};
    dom.window.eval(script);
    const form = document.querySelector('form');
    const type = form.elements.workType;
    const picker = form.querySelector('[data-team-picker]');
    assert.equal(picker.hidden, true);
    assert.equal(form.querySelector('[data-native-team]'), null);

    type.value = 'GROUP';
    type.dispatchEvent(new Event('change', {bubbles: true}));
    assert.equal(picker.hidden, false);
    dom.window.FcmsChoices.init();
    const add = picker.querySelector('[data-team-add]');
    add.click();
    add.click();
    assert.deepEqual(new FormData(form).getAll('participants'), ['2']);

    type.value = 'INDIVIDUAL';
    type.dispatchEvent(new Event('change', {bubbles: true}));
    assert.deepEqual(new FormData(form).getAll('participants'), []);
});
