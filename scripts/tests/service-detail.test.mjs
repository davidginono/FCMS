import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {JSDOM} from 'jsdom';

const source=readFileSync('src/main/resources/static/js/service-detail.js','utf8');
test('service tabs retain the field search and support keyboard activation',()=>{
    const dom=new JSDOM(`<body class="aws-console"><template id="resource-table-labels" data-search-page="Search this page" data-no-matches="No matching records." data-select="Select" data-refresh="Refresh"></template>
        <div data-service-detail>
        <div id="fcms-detail-labels" data-sections="Sections"></div><div data-detail-panels>
        <div id="overview" data-detail-panel="Overview"></div>
        <div id="fields" class="erp-table-wrap" data-resource-table="service-fields" data-detail-panel="Fields">
            <div class="app-table-titlebar"><h2>Fields</h2></div>
            <div class="aws-filter-toolbar"><label>Search this page<input type="search" data-aws-table-search data-field-search></label></div>
            <div class="erp-table-scroll"><table class="erp-table" data-table-sort-mode="local">
            <thead><tr><th>Code</th><th>Account</th></tr></thead><tbody>
            <tr data-field-record><td>112001</td><td>System receivable</td></tr>
            <tr data-field-record><td>511001</td><td>Income</td></tr></tbody></table></div>
        </div><div id="subledgers" data-detail-panel="Clients"></div></div></div>`,{url:'https://example.test/catalog/services/1',runScripts:'outside-only',pretendToBeVisual:true});
    const w=dom.window,d=w.document;
    w.eval(readFileSync("src/main/resources/static/js/resource-details.js","utf8"));
    w.ConsoleResourceDetails.init();
    w.WorkspaceNavigation={onReady:callback=>callback()};
    w.matchMedia=()=>({matches:false,addEventListener(){}});
    w.eval(readFileSync('src/main/resources/static/js/resource-table.js','utf8'));
    w.eval(source);
    assert.equal(d.querySelectorAll('#fields input[type=search]').length,1);
    const tabs=d.querySelectorAll('[role=tab]');
    assert.equal(tabs[0].getAttribute('aria-selected'),'true');
    tabs[0].dispatchEvent(new w.KeyboardEvent('keydown',{key:'ArrowRight'}));
    assert.equal(d.activeElement,tabs[1]);
    const search=d.querySelector('[data-field-search]');
    search.value='112001';
    search.dispatchEvent(new w.Event('input'));
    assert.deepEqual([...d.querySelectorAll('[data-field-record]')].map(r=>r.hidden),[false,true]);
    tabs[2].click();
    assert.equal(w.location.hash,'#subledgers');
    assert.equal(d.querySelector('#subledgers').hidden,false);
    tabs[1].click();
    assert.equal(search.value,'112001');
    search.value='unavailable';
    search.dispatchEvent(new w.Event('input'));
    assert.equal(d.querySelector('.resource-table-no-matches').hidden,false);
    search.value='';
    search.dispatchEvent(new w.Event('input'));
    assert.equal(d.querySelector('.resource-table-no-matches').hidden,true);
    assert.equal(d.querySelectorAll('[data-field-record]:not([hidden])').length,2);
    w.close();
});
