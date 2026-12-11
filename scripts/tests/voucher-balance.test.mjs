import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {JSDOM} from 'jsdom';

const source=await readFile(new URL('../../src/main/resources/static/js/accounting-entry.js',import.meta.url),'utf8');
const rowJsp=await readFile(new URL('../../src/main/webapp/WEB-INF/jsp/accounting/vouchers/row.jspf',import.meta.url),'utf8');
const summary=rowJsp.slice(rowJsp.indexOf('<div class="voucher-transaction-balance"'),rowJsp.lastIndexOf('</section>'));
const labels={
 en:{balanced:'Balanced',unbalanced:'Unbalanced',incomplete:'Incomplete'},
 sw:{balanced:'Imesawazika',unbalanced:'Haijasawazika',incomplete:'Haijakamilika'}
};

function setup(t,kind='JOURNAL',lang='en',entries=[['DEBIT','0.10'],['CREDIT','0.10']],configured=false) {
 const balance=summary.replace(/<spring:message code=['"]voucher\.([^'"]+)['"]\s*\/>/g,(_,key)=>labels[lang][key]??key);
 const entry=(side,amount,index)=>`<div data-split-entry><input type="hidden" data-entry-field="side" name="rows[0].entries[${index}].side" value="${side}"><select data-entry-field="accountId" name="rows[0].entries[${index}].accountId"><option value="1">Synthetic account</option></select><input data-entry-field="amount" name="rows[0].entries[${index}].amount" type="number" min="0.01" max="999999999999.99" step="0.01" required value="${amount}"><button type="button" data-remove-entry>Remove</button></div>`;
 const dom=new JSDOM(`<html lang="${lang}"><form data-voucher-form data-kind="${kind}" data-voucher-base="/accounting/vouchers/test">
 <input name="_csrf" value="synthetic-csrf"><input name="requestKey" value="synthetic-key">
 <input name="date" value=""><output data-voucher-number></output><button type="button" data-number-retry></button><span data-number-error></span>
 <select data-voucher-activity><option value="">Manual</option><option value="EQUITY">Equity</option><option value="1" ${configured?'selected':''}>Activity</option></select><select name="cashFlow"><option value="NONE">None</option></select>
 <div data-equity-only hidden><select name="equityChoice" data-equity-control disabled><option value="">Choose</option><option value="TRANSFER">Transfer</option></select><textarea name="equityReason" data-equity-control disabled></textarea></div><div data-voucher-rows><section data-voucher-row><h3><span data-row-number>1</span></h3><button type="button" data-remove-voucher-row>Remove transaction</button>

 <div data-row-activity-field><select data-row-activity name="rows[0].activityId"><option value="">Manual</option><option value="11">Training</option><option value="22">Hosting</option></select></div>
 <div data-configured-row><select data-voucher-mapping><option value="">Choose</option><option value="1:TOTAL" ${configured?'selected':''}>Template</option></select><input type="hidden" name="rows[0].mappingId"><input type="hidden" name="rows[0].component" value="TOTAL"></div>
 <div data-manual-description><input name="rows[0].description" value="Synthetic transaction"></div>
 <div data-configured-amount><input type="number" data-voucher-amount name="rows[0].amount" min="0.01" max="999999999999.99" step="0.01" required value="10.25"></div>
 <div data-manual-row><div data-split-list>${entries.map(([side,amount],index)=>entry(side,amount,index)).join('')}</div><button type="button" data-add-entry="DEBIT">Add debit</button><button type="button" data-add-entry="CREDIT">Add credit</button></div>${balance}</section></div>
 <button type="button" data-add-voucher-row>Add transaction</button><div data-voucher-status></div><output data-voucher-total></output>
 <template data-voucher-entry-template><div data-split-entry><input type="hidden" data-entry-field="side"><label data-entry-account-label></label><select data-entry-field="accountId"><option value=""></option></select><label data-entry-amount-label></label><input type="number" min="0.01" max="999999999999.99" step="0.01" required data-entry-field="amount"><button type="button" data-remove-entry>Remove</button></div></template>
 <span data-debit-label>Debit</span><span data-credit-label>Credit</span><button type="submit">Submit</button></form></html>`,{url:'http://localhost/',runScripts:'outside-only'});
 t.after(()=>dom.window.close());
 const w=dom.window,d=w.document,form=d.querySelector('form');
 w.eval(source);d.dispatchEvent(new w.Event('DOMContentLoaded'));
 const rows=()=>[...d.querySelector('[data-voucher-rows]').children];
 const set=(control,value,event='input')=>{control.value=value;control.dispatchEvent(new w.Event(event,{bubbles:true}));};
 const totals=row=>Object.fromEntries(['debit','credit','difference'].map(key=>[key,row.querySelector(`[data-transaction-${key}]`).textContent]));
 const state=row=>row.querySelector('[data-transaction-balance]').dataset.balanceState;
 return {w,d,form,rows,set,totals,state};
}

for(const kind of ['RECEIPT','PAYMENT','JOURNAL']) {
 test(`${kind}: live totals use exact cents and retain signed one-cent differences`,t=>{
  const {d,rows,set,totals,state}=setup(t,kind,'en',[['DEBIT','0.10'],['DEBIT','0.20'],['CREDIT','0.30']]);
  const row=rows()[0],credit=row.querySelectorAll('[data-entry-field=amount]')[2];
  assert.deepEqual(totals(row),{debit:'0.30',credit:'0.30',difference:'0.00'});assert.equal(state(row),'balanced');
  set(credit,'0.31');assert.deepEqual(totals(row),{debit:'0.30',credit:'0.31',difference:'-0.01'});assert.equal(state(row),'unbalanced');
  set(credit,'0.29','change');assert.equal(totals(row).difference,'0.01');
  set(credit,'0.30');assert.equal(state(row),'balanced');
  assert.equal(d.querySelector('[data-voucher-total]').textContent,'0.30');
 });
 test(`${kind}: configured pairs update on input and mapping changes`,t=>{
  const {rows,set,totals,state}=setup(t,kind,'en',[],true),row=rows()[0];
  assert.deepEqual(totals(row),{debit:'10.25',credit:'10.25',difference:'0.00'});assert.equal(state(row),'balanced');
  set(row.querySelector('[data-voucher-amount]'),'12.34');assert.equal(totals(row).credit,'12.34');
  set(row.querySelector('[data-voucher-mapping]'),'','change');assert.equal(state(row),'incomplete');
  set(row.querySelector('[data-voucher-mapping]'),'1:TOTAL','change');assert.equal(state(row),'balanced');
 });
}

test('transactions remain independent; added and removed entries/rows recalculate and reindex',t=>{
 const {d,rows,set,totals,state}=setup(t);
 d.querySelector('[data-add-voucher-row]').click();
 assert.equal(rows().length,2);assert.equal(state(rows()[1]),'incomplete');
 const amounts=rows()[1].querySelectorAll('[data-entry-field=amount]');set(amounts[0],'0.10');set(amounts[1],'0.11');
 set(rows()[0].querySelector('[data-entry-field=amount]'),'0.11');
 assert.equal(totals(rows()[0]).difference,'0.01');assert.equal(totals(rows()[1]).difference,'-0.01');
 assert.ok(rows().every(row=>state(row)==='unbalanced'));
 rows()[1].querySelector('[data-add-entry=DEBIT]').click();
 const added=rows()[1].querySelector('[data-split-entry]:last-child');set(added.querySelector('[data-entry-field=amount]'),'0.01');
 assert.equal(state(rows()[1]),'balanced');added.querySelector('[data-remove-entry]').click();assert.equal(state(rows()[1]),'unbalanced');
 rows()[0].querySelector('[data-remove-voucher-row]').click();
 assert.equal(rows().length,1);assert.equal(totals(rows()[0]).difference,'-0.01');
 assert.ok([...rows()[0].querySelectorAll('[name]')].every(control=>control.name.startsWith('rows[0].')));
});

test('blank, zero, excessive-precision and negative amounts never show balanced',t=>{
 const {rows,set,state,totals}=setup(t),row=rows()[0],amounts=row.querySelectorAll('[data-entry-field=amount]');
 for(const value of ['', '0', '0.001', '-1']) {
  set(amounts[0],value);set(amounts[1],value);assert.equal(state(row),'incomplete');
 }
 assert.equal(totals(row).difference,'—');
 set(amounts[0],'0.10');set(amounts[1],'0.10');assert.equal(state(row),'balanced');
});

test('maximum amounts preserve pennies and localize Kiswahili status',t=>{
 const {rows,set,totals,state}=setup(t,'PAYMENT','sw',[['DEBIT','999999999999.99'],['CREDIT','999999999999.98']]);
 const row=rows()[0];assert.equal(totals(row).difference,'0.01');assert.equal(state(row),'unbalanced');
 assert.equal(row.querySelector('[data-transaction-balance-status]').textContent,'Haijasawazika');
 set(row.querySelectorAll('[data-entry-field=amount]')[1],'999999999999.99');assert.equal(state(row),'balanced');
 assert.equal(row.querySelector('[data-transaction-balance-status]').textContent,'Imesawazika');
 assert.equal(totals(row).debit,'999,999,999,999.99');
});

test('mode switches and repeat initialization preserve bindings without submitting or storing values',t=>{
 const {w,d,form,rows,set,state}=setup(t);let submissions=0;form.addEventListener('submit',()=>submissions++);
 set(d.querySelector('[data-voucher-activity]'),'1','change');assert.equal(state(rows()[0]),'incomplete');
 rows()[0].querySelector('[data-voucher-mapping]').add(new w.Option('Template','1:TOTAL'));
 set(rows()[0].querySelector('[data-voucher-mapping]'),'1:TOTAL','change');
 set(rows()[0].querySelector('[data-voucher-amount]'),'5');assert.equal(state(rows()[0]),'balanced');
 set(d.querySelector('[data-voucher-activity]'),'','change');assert.equal(state(rows()[0]),'balanced');
 const amounts=rows()[0].querySelectorAll('[data-entry-field=amount]');set(amounts[0],'2');set(amounts[1],'2');
 w.eval(source);d.dispatchEvent(new w.Event('DOMContentLoaded'));assert.equal(state(rows()[0]),'balanced');
 assert.equal(form.querySelector('[name=_csrf]').value,'synthetic-csrf');assert.equal(form.querySelector('[name=requestKey]').value,'synthetic-key');
 assert.equal(submissions,0);assert.equal(w.localStorage.length,0);assert.equal(w.sessionStorage.length,0);
 assert.equal(form.querySelector('[data-transaction-balance]').getAttribute('aria-live'),'polite');
 assert.equal(form.querySelectorAll('[data-transaction-balance] [name]').length,0);
});

for(const kind of ['RECEIPT','PAYMENT','JOURNAL']) test(`${kind}: Equity reveals required movement controls and preserves manual entries`,t=>{
 const {d,w,form,rows,set,state}=setup(t,kind);
 const activity=d.querySelector('[data-voucher-activity]'),entries=rows()[0].querySelectorAll('[data-split-entry]');
 set(activity,'EQUITY','change');
 assert.equal(d.querySelector('[data-equity-only]').hidden,false);
 for(const control of d.querySelectorAll('[data-equity-control]')) {assert.equal(control.disabled,false);assert.equal(control.required,true);}
 assert.equal(rows()[0].querySelector('[data-voucher-mapping]').disabled,true);
 assert.equal(rows()[0].querySelector('[data-split-entry]'),entries[0]);assert.equal(state(rows()[0]),'balanced');
 set(form.elements.equityChoice,'TRANSFER','change');set(form.elements.equityReason,'Synthetic reason');
 assert.equal(new w.FormData(form).get('equityChoice'),'TRANSFER');
 d.querySelector('[data-add-voucher-row]').click();assert.equal(rows().length,2);assert.equal(rows()[1].querySelectorAll('[data-split-entry]').length,2);
 set(activity,'','change');assert.equal(d.querySelector('[data-equity-only]').hidden,true);assert.equal(new w.FormData(form).has('equityChoice'),false);
 set(activity,'EQUITY','change');assert.equal(form.elements.equityReason.value,'Synthetic reason');
 set(activity,'1','change');assert.equal(d.querySelector('[data-equity-only]').hidden,true);assert.equal(rows()[0].querySelector('[data-voucher-mapping]').disabled,false);
});

test('separate activities filter each row and removing one preserves surviving controls',t=>{
 const {w,d,form,rows,set,state}=setup(t,'RECEIPT');
 let submissions=0;form.addEventListener('submit',()=>submissions++);
 const add=d.querySelector('[data-add-voucher-row]');
 const [first]=rows();
 add.click();add.click();
 const [,second,manual]=rows();
 for(const [row,id,template,amount] of [[first,'11','101:TOTAL','10.25'],[second,'22','202:TOTAL','12.00']]){
  set(row.querySelector('[data-row-activity]'),id,'change');
  const mapping=row.querySelector('[data-voucher-mapping]');
  assert.match(mapping.dataset.choiceUrl,new RegExp('activityId='+id+'$'));
  mapping.add(new w.Option('Template',template));
  set(mapping,template,'change');
  set(row.querySelector('[data-voucher-amount]'),amount);
  assert.equal(state(row),'balanced');
  assert.equal(row.querySelector('[data-entry-field=accountId]').disabled,true);
 }
 assert.equal(manual.querySelector('[data-voucher-mapping]').disabled,true);
 assert.equal(manual.querySelector('[data-entry-field=accountId]').disabled,false);
 first.querySelector('[data-remove-voucher-row]').click();
 assert.deepEqual(rows(),[second,manual]);
 assert.equal(second.querySelector('[data-row-activity]').name,'rows[0].activityId');
 assert.equal(second.querySelector('[data-voucher-mapping]').value,'202:TOTAL');
 assert.equal(second.querySelector('[data-voucher-amount]').value,'12.00');
 assert.equal(submissions,0);
});
