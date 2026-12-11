import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const source = await readFile(new URL('../../src/main/resources/static/js/user-permissions.js', import.meta.url), 'utf8');
const resourceTable = await readFile(new URL('../../src/main/resources/static/js/resource-table.js', import.meta.url), 'utf8');
const ux = await readFile(new URL('../../src/main/resources/static/js/form-ux.js', import.meta.url), 'utf8');
const bundles = {clerk:['account.write','accounting.write'],staff:['account.write','leave.write'],admin:['account.write','iam.user.manage'],director:['account.write','leave.review']};
function harness(extras = [], selected = 'clerk', excluded = []) {
    const claims = [...new Set([...Object.values(bundles).flat(), 'backup.manage'])];
    const dom = new JSDOM(`<form method="post" class="fcms-form" data-user-permissions><input type="hidden" name="permissionsSubmitted" value="true"><select id="roleId" name="roleId">${Object.entries(bundles).map(([role, defaults]) => `<option value="${role}" data-default-claims="${defaults.join(' ')}" ${role === selected ? 'selected' : ''}>${role}</option>`).join('')}</select>${claims.map(claim => `<label><input type="checkbox" name="claims" value="${claim}" data-role-permission ${!excluded.includes(claim) && (extras.includes(claim) || bundles[selected].includes(claim)) ? 'checked' : ''}></label>`).join('')}</form><div id="fcms-discard-modal" hidden><div role="dialog"><div class="app-modal-actions"><button data-fcms-keep>Keep</button><button data-fcms-discard>Discard</button></div></div></div>`, {url:'http://fcms.test/admin/users/new', runScripts:'outside-only'});
    const {window} = dom;
    window.WorkspaceNavigation = {onReady:callback => callback()};
    const form = window.document.querySelector('form'), role = form.querySelector('select');
    window.eval(ux);
    window.eval(source);
    const input = claim => form.querySelector(`input[type=checkbox][value="${claim}"]`);
    const choose = value => {role.value = value; role.dispatchEvent(new window.Event('change', {bubbles:true}));};
    const submitted = () => [...new window.FormData(form).getAll('claims')].sort();
    return {dom,window,form,input,choose,submitted};
}

test('each role checks its defaults and every checked permission remains editable and submitted', t => {
    const h = harness(); t.after(() => h.dom.window.close());
    for (const [role, defaults] of Object.entries(bundles)) {
        h.choose(role);
        for (const input of h.form.querySelectorAll('[data-role-permission]')) {
            assert.equal(input.checked, defaults.includes(input.value));
            assert.equal(input.disabled, false);
        }
        assert.deepEqual(h.submitted(), [...defaults].sort());
    }
});

test('edit and validation recovery retain unchecked defaults and additional selections', t => {
    const h = harness(['backup.manage'], 'clerk', ['accounting.write']); t.after(() => h.dom.window.close());
    assert.equal(h.input('accounting.write').checked, false);
    h.choose('staff');
    assert.equal(h.input('accounting.write').checked, false);
    assert.equal(h.input('accounting.write').disabled, false);
    h.input('accounting.write').click();
    h.choose('clerk');
    assert.equal(h.input('accounting.write').checked, true);
    h.choose('director');
    assert.equal(h.input('accounting.write').checked, true);
    assert.deepEqual(h.submitted(), [...bundles.director,'accounting.write','backup.manage'].sort());
});

test('a manually added permission survives a temporary role inheritance and is not duplicated', t => {
    const h = harness([], 'staff'); t.after(() => h.dom.window.close());
    h.input('iam.user.manage').click();
    h.choose('admin');
    assert.deepEqual(h.submitted(), [...bundles.admin].sort());
    h.choose('director');
    assert.deepEqual(h.submitted(), [...bundles.director,'iam.user.manage'].sort());
    h.choose('admin');
    h.window.eval(source);
    assert.deepEqual(h.submitted(), [...bundles.admin].sort());
    assert.equal(h.form.querySelectorAll('input[name=claims][value="iam.user.manage"]').length, 1);
});

test('reset restores the original role and explicit grants', async t => {
    const h = harness(['backup.manage']); t.after(() => h.dom.window.close());
    h.input('backup.manage').click();
    h.input('account.write').click();
    h.choose('director');
    h.form.reset();
    h.form.querySelector('select').dispatchEvent(new h.window.Event('change', {bubbles:true}));
    await new Promise(resolve => setTimeout(resolve, 0));
    assert.equal(h.form.querySelector('select').value, 'clerk');
    assert.equal(h.input('accounting.write').disabled, false);
    assert.equal(h.input('account.write').checked, true);
    assert.deepEqual(h.submitted(), [...bundles.clerk,'backup.manage'].sort());
});

test('initial defaults stay pristine while role changes trigger shared unsaved-change protection', t => {
    const h = harness(); t.after(() => h.dom.window.close());
    const before = new h.window.Event('beforeunload', {cancelable:true});
    h.window.dispatchEvent(before);
    assert.equal(before.defaultPrevented, false);
    h.input('account.write').click();
    const unchecked = new h.window.Event('beforeunload', {cancelable:true});
    h.window.dispatchEvent(unchecked);
    assert.equal(unchecked.defaultPrevented, true);
    h.input('account.write').click();
    h.choose('staff');
    const changed = new h.window.Event('beforeunload', {cancelable:true});
    h.window.dispatchEvent(changed);
    assert.equal(changed.defaultPrevented, true);
});

test('an unchecked role default stays unchecked through role switching and can be re-enabled', t => {
    const h = harness(); t.after(() => h.dom.window.close());
    h.input('account.write').click();
    for (const role of Object.keys(bundles)) {
        h.choose(role);
        assert.equal(h.input('account.write').checked, false);
        assert.equal(h.submitted().includes('account.write'), false);
    }
    h.input('account.write').click();
    assert.equal(h.submitted().includes('account.write'), true);
});

test('an explicitly empty selection survives validation initialization without restoring defaults', t => {
    const h = harness([], 'clerk', bundles.clerk); t.after(() => h.dom.window.close());
    assert.deepEqual(h.submitted(), []);
    assert.equal(h.form.elements.permissionsSubmitted.value, 'true');
    h.window.eval(source);
    assert.deepEqual(h.submitted(), []);
});

test('the Access matrix searches, sorts, pages and restores grant inputs in the existing form', t => {
    const row = (label, resource, action) => `<tr data-claim-row data-claim-key="${resource}">
        <th scope="row"><span class="access-matrix-name">${label}</span></th>
        ${['read', 'write'].map(column => `<td data-claim-action="${column}">${column === action
            ? `<input type="checkbox" name="claims" data-role-permission value="${resource}.${action}" ${resource === 'leave' || resource === 'accounting' ? 'checked' : ''}>`
            : '<span>Not applicable</span>'}</td>`).join('')}</tr>`;
    const rows = row('Leave', 'leave', 'read') + row('Accounting', 'accounting', 'write')
        + Array.from({length: 10}, (_, n) => row(`Feature ${n}`, `feature-${n}`, 'read')).join('');
    const dom = new JSDOM(`<form method="post" class="fcms-form" data-user-permissions data-form-unordered-fields="claims">
        <input type="hidden" name="_csrf" value="kept">
        <select id="roleId" name="roleId"><option data-default-claims="accounting.write">Clerk</option></select>
        <section data-resource-table="user-permissions" data-access-matrix data-table-page-size="10" data-table-pagination-mode="external" data-aws-no-refresh="true">
            <div class="app-table-titlebar"><h2>Access matrix <span class="app-table-count" data-access-count></span></h2>
                <div class="app-table-toolbar"><button type="button" data-table-command data-restore-default-claims>Restore defaults</button></div>
            </div>
            <div class="aws-filter-toolbar resource-table-search"><label><input type="search" data-access-search></label></div>
            <div class="erp-table-scroll"><table class="erp-table" data-table-sort-mode="none">
                <thead><tr><th data-table-identifier data-access-sort="claim">Permission claim</th>
                    <th data-table-column-locked data-access-sort="read">Read</th>
                    <th data-table-column-locked data-access-sort="write">Write</th></tr></thead>
                <tbody>${rows}</tbody>
            </table></div><p data-access-empty hidden>No matching permission claims.</p>
        </section></form><div id="fcms-discard-modal" hidden>
            <div role="dialog"><button data-fcms-keep>Keep</button><button data-fcms-discard>Discard</button></div>
        </div><template id="resource-table-labels" data-records="Records"></template>`,
    {url:'http://fcms.test/admin/users/1/edit', runScripts:'outside-only'});
    t.after(() => dom.window.close());
    const {window} = dom;
    window.WorkspaceNavigation = {onReady: callback => callback()};
    window.HTMLDialogElement.prototype.showModal = function () { this.open = true; };
    window.HTMLDialogElement.prototype.close = function () { this.open = false; this.dispatchEvent(new window.Event('close')); };
    window.eval(ux);
    window.eval(resourceTable);
    window.eval(source);
    const form = window.document.querySelector('form');
    const matrix = form.querySelector('[data-access-matrix]');
    const search = matrix.querySelector('[data-access-search]');
    const visible = () => [...matrix.querySelectorAll('[data-claim-row]:not([hidden])')].map(item => item.dataset.claimKey);
    const submitted = () => [...new window.FormData(form).getAll('claims')].sort();
    const find = value => {search.value = value; search.dispatchEvent(new window.Event('input', {bubbles:true}));};
    const dirty = () => {
        const event = new window.Event('beforeunload', {cancelable:true});
        window.dispatchEvent(event);
        return event.defaultPrevented;
    };
    assert.deepEqual(visible().slice(0, 2), ['accounting', 'leave']);
    assert.equal(visible().length, 10);
    assert.equal(matrix.querySelector('[data-access-count]').textContent, '(12)');
    assert.equal(dirty(), false);
    find('leave.read');
    assert.deepEqual(visible(), ['leave']);
    assert.deepEqual(submitted(), ['accounting.write', 'leave.read']);
    assert.equal(search.dispatchEvent(new window.KeyboardEvent('keydown', {key:'Enter', bubbles:true, cancelable:true})), false);
    find('absent');
    assert.equal(matrix.querySelector('[data-access-empty]').hidden, false);
    find('');
    const header = matrix.querySelector('[data-access-sort="write"]');
    header.querySelector('button').click();
    assert.equal(header.getAttribute('aria-sort'), 'ascending');
    assert.equal(dirty(), false);
    [...matrix.querySelectorAll('.resource-table-page-number')].find(item => item.textContent === '2').click();
    assert.equal(visible().length, 2);
    assert.deepEqual(submitted(), ['accounting.write', 'leave.read']);
    assert.equal(dirty(), false);

    matrix.querySelector('.resource-table-preferences-button').click();
    const preferences = window.document.querySelector('dialog');
    assert.equal(preferences.querySelector('.resource-table-column-options'), null);
    preferences.querySelector('input[name="pageSize"][value="30"]').checked = true;
    preferences.querySelector('form').dispatchEvent(new window.Event('submit', {bubbles:true, cancelable:true}));
    assert.equal(visible().length, 12);
    find('Leave');
    matrix.querySelector('[aria-haspopup="menu"]').click();
    matrix.querySelector('[data-restore-default-claims]').click();
    assert.deepEqual(submitted(), ['accounting.write']);
    assert.equal(new window.FormData(form).get('_csrf'), 'kept');
    assert.equal(dirty(), true);
});
