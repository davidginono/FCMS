import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const assets = new URL('../../src/main/resources/static/js/', import.meta.url);
const details = await readFile(new URL('resource-details.js', assets), 'utf8');
const split = await readFile(new URL('resource-split-view.js', assets), 'utf8');
const tables = await readFile(new URL('resource-table.js', assets), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));
const labels = `<div id="fcms-detail-labels" hidden data-sections="Record sections" data-copy="Copy {0}"
    data-copied="Copied" data-copy-failed="Copy failed"></div>`;

function setup(t, body, path = '/records/1', clipboard) {
    const dom = new JSDOM(labels + body, {
        url: 'https://fcms.test' + path,
        runScripts: 'outside-only',
        pretendToBeVisual: true,
    });
    t.after(() => dom.window.close());
    const w = dom.window;
    const d = w.document;
    w.WorkspaceNavigation = {onReady: init => init()};
    if (clipboard) Object.defineProperty(w.navigator, 'clipboard', {value: clipboard});
    w.eval(details);
    return {w, d};
}

function pages(review = '', first = 'Overview') {
    return `<main class="resource-detail"><div data-detail-panels>
      <section id="detail-overview" data-detail-panel="${first}"><h2>Overview</h2></section>
      <section id="detail-review" data-detail-panel="Review"><h2 id="state">Review</h2>
        <form action="/records/1/review" method="post">
          <input name="_csrf" type="hidden" value="test-token">
          <label for="reason">Reason</label>
          <textarea id="reason" name="reason" required></textarea>${review}
          <button type="submit" formaction="/records/1/reject">Reject</button>
        </form>
      </section>
    </div></main>`;
}

test('keyboard tabs use stable anchors and keep the review form and its native submitter mounted', t => {
    const {w, d} = setup(t, pages(), '/records/1?review=5#state');
    const [overview, review] = d.querySelectorAll('[role=tab]');
    const form = d.querySelector('form');
    const reason = form.elements.reason;
    reason.value = 'Retain my reason';
    const key = (tab, name) => tab.dispatchEvent(new w.KeyboardEvent('keydown', {key: name, bubbles: true}));
    assert.equal(review.getAttribute('aria-selected'), 'true');
    assert.equal(w.location.hash, '#state');

    key(review, 'ArrowRight');
    assert.equal(d.activeElement, overview);
    assert.equal(overview.tabIndex, 0);
    assert.equal(review.tabIndex, -1);
    assert.equal(d.getElementById('detail-review').hidden, true);
    assert.equal(w.location.hash, '#detail-overview');
    assert.equal(w.location.search, '?review=5');
    key(overview, 'End');
    assert.equal(d.activeElement, review);
    assert.equal(review.getAttribute('aria-controls'), 'detail-review');
    assert.equal(d.getElementById('detail-review').getAttribute('aria-labelledby'), review.id);
    assert.equal(d.querySelector('form'), form);
    assert.equal(form.elements.reason, reason);
    assert.equal(reason.value, 'Retain my reason');
    assert.equal(form.elements._csrf.value, 'test-token');
    assert.equal(form.querySelector('button').getAttribute('formaction'), '/records/1/reject');
});

test('server and native validation reveal the owning section ahead of a previously selected tab', t => {
    const {w, d} = setup(t, pages('<span role="alert">Enter a reason</span>'), '/records/1#detail-overview');
    const [overview, review] = d.querySelectorAll('[role=tab]');
    assert.equal(review.getAttribute('aria-selected'), 'true');
    assert.equal(w.location.hash, '#detail-review');
    overview.click();
    assert.equal(d.querySelector('#reason').checkValidity(), false);
    assert.equal(review.getAttribute('aria-selected'), 'true');
});

test('one section stays visible, and reinitialization creates a single tab list', t => {
    const {w, d} = setup(t, pages('').replace(/<section id="detail-overview".*?<\/section>/, ''));
    w.ConsoleResourceDetails.init();
    assert.equal(d.querySelector('[role=tablist]'), null);
    assert.equal(d.querySelector('#detail-review').hidden, false);

    d.querySelector('main').outerHTML = pages();
    w.ConsoleResourceDetails.init();
    w.ConsoleResourceDetails.init();
    assert.equal(d.querySelectorAll('[role=tablist]').length, 1);
});

test('copy controls are opt-in and disclose results without changing the native link or register', async t => {
    const copied = [];
    const {w, d} = setup(t, `<div data-detail-copy-value>ABC in a register</div>
      <main class="resource-detail"><dl><div><dt>Reference</dt><dd>
        <a data-detail-copy-value href="/records/2">ABC-2</a></dd></div></dl>
        <details data-detail-actions><summary>Actions</summary><a href="/records/1/pdf">PDF</a></details>
      </main>`, '/records/1', {writeText: async value => copied.push(value)});
    const button = d.querySelector('.detail-copy');
    assert.equal(d.querySelectorAll('.detail-copy').length, 1);
    assert.equal(button.getAttribute('aria-label'), 'Copy Reference');
    button.click();
    await flush();
    assert.deepEqual(copied, ['ABC-2']);
    assert.equal(d.querySelector('[role=status]').textContent, 'Copied');
    assert.equal(d.querySelector('[data-detail-copy-value][href]').pathname, '/records/2');

    const disclosure = d.querySelector('details');
    disclosure.open = true;
    disclosure.querySelector('a').focus();
    disclosure.querySelector('a').dispatchEvent(new w.KeyboardEvent('keydown', {key: 'Escape', bubbles: true}));
    assert.equal(disclosure.open, false);
    assert.equal(d.activeElement, disclosure.querySelector('summary'));
});

test('the split preview only displays selected authorized facts and clears them on reset', async t => {
    const {w, d} = setup(t, `<section data-resource-table="gl-accounts" data-resource-split>
      <div class="resource-table-utilities"><button class="resource-table-preferences-button"><svg></svg></button></div>
      <div class="erp-table-scroll"><table><thead><tr><th>Select</th><th>Code</th><th>Name</th><th>Status</th></tr></thead>
      <tbody><tr><td><input type="checkbox"></td><td><a id="expand" role="button" href="/children">Expand</a>
      <a data-detail-copy-value href="/accounting/accounts/5">101</a></td><td data-coa-name>Cash</td><td><span class="detail-status">Active</span></td>
      </tr></tbody></table></div></section>`, '/accounting/accounts', {writeText: async () => {}});
    const region = d.querySelector('section');
    w.eval(split);
    w.ResourceSplitView.init(region, {
        selectable: true,
        labels: {showDetails: 'Show details', selectRecord: 'Select a record', details: 'Details', close: 'Close'},
        headers: [...d.querySelectorAll('th')],
        originalCells: row => [...row.cells],
    });
    const panel = d.querySelector('.resource-split-panel');
    const check = d.querySelector('tbody input');
    check.click();
    await flush();
    assert.equal(panel.hidden, true);
    d.querySelector('[aria-expanded=false][aria-controls="' + panel.id + '"]').click();
    assert.equal(panel.hidden, false);
    assert.equal(panel.querySelector('h2').textContent, 'Cash');
    assert.equal(panel.querySelector('.detail-facts a').pathname, '/accounting/accounts/5');
    assert.equal(panel.querySelector('.detail-status').textContent, 'Active');
    assert.equal(panel.querySelector('#expand'), null);
    assert.equal(panel.querySelector('a[role=button]'), null);
    assert.equal(panel.querySelector('.detail-copy').getAttribute('aria-label'), 'Copy Code');
    check.checked = false;
    region.dispatchEvent(new w.Event('resource-table:reset'));
    await flush();
    assert.equal(panel.querySelector('h2').textContent, 'Select a record');
    assert.equal(panel.querySelector('.detail-facts'), null);
});

test('nested table refresh keeps the selected details panel in the URL', async t => {
    const table = `<section data-resource-table="history" data-table-selection="none">
        <div class="app-table-titlebar"><h2>History</h2></div>
        <div class="erp-table-scroll"><table><thead><tr><th>Code</th></tr></thead>
        <tbody><tr><td>Version one</td></tr></tbody></table></div>
      </section>`;
    const {w, d} = setup(t, pages(table));
    w.matchMedia = () => ({matches: false, addEventListener() {}});
    w.fetch = async url => {
        assert.equal(new URL(url).hash, '#detail-review');
        return {ok: true, redirected: false, text: async () => table.replace('Version one', 'Version two')};
    };
    w.eval(tables);
    d.querySelector('#detail-review-tab').click();
    d.querySelector('[data-resource-refresh]').click();
    await flush();
    assert.equal(w.location.hash, '#detail-review');
    assert.equal(d.querySelector('tbody td').textContent, 'Version two');
});

test('header actions share one disclosure and preserve forms, primary links and report navigation',t=>{
    const {d,w}=setup(t,`<template id="fcms-header-actions"><details data-detail-actions><summary>Actions</summary><div class="detail-action-list"></div></details></template>
      <div class="app-page-header"><div class="app-actions">
        <a class="app-btn btn-neutral" href="/edit">Edit</a>
        <form method="post" action="/complete"><input name="_csrf" value="fixture"><button class="app-btn btn-neutral">Complete</button></form>
        <a class="app-btn btn-launch" href="/new">Create</a>
      </div></div>`);
    const bar=d.querySelector('.app-actions'),menu=bar.querySelector('details');
    assert.equal(bar.querySelectorAll(':scope > details').length,1);
    assert.equal(bar.querySelector(':scope > .btn-launch').textContent,'Create');
    assert.equal(menu.querySelector('button').form.elements._csrf.value,'fixture');
    menu.open=true;
    menu.querySelector('button').dispatchEvent(new w.KeyboardEvent('keydown',{key:'Escape',bubbles:true}));
    assert.equal(menu.open,false);
    assert.equal(d.activeElement,menu.querySelector('summary'));
    bar.innerHTML='<a class="app-btn btn-neutral" href="/print">Print</a><a class="app-btn btn-neutral" href="/pdf">PDF</a>';
    d.dispatchEvent(new w.Event('workspace:report-navigated'));
    w.ConsoleResourceDetails.init();
    assert.equal(bar.querySelectorAll('details').length,1);
    assert.equal(bar.querySelectorAll('.detail-action-list a').length,2);
    bar.innerHTML='<a class="app-btn btn-neutral" href="/edit">Edit</a>';
    w.ConsoleResourceDetails.init();
    assert.equal(bar.querySelector('details'),null);
});
