import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {JSDOM} from 'jsdom';

test('service rows keep values and stable labels while reindexing repeated fields',()=>{
    const dom=new JSDOM('<form><div data-service-editor><fieldset data-service-field><legend><span data-field-number></span></legend>'
        +'<div class="fcms-field"><label for="name-0">Name</label><input id="name-0" name="fields[0].nameEn" value="Receivable"></div>'
        +'<div class="fcms-field"><label for="account-0">Account</label><select id="account-0" name="fields[0].accountId"><option value=""></option><option value="2" selected>Fees</option></select></div>'
        +['up','down','remove'].map(action=>'<button name="command" value="'+action+'-0">'+action+'</button>').join('')
        +'</fieldset><button name="command" value="add">Add</button></div></form>',{runScripts:'outside-only'});
    const w=dom.window,d=w.document;
    w.eval(readFileSync('src/main/resources/static/js/service-fields.js','utf8'));
    const click=command=>d.querySelector('button[value="'+command+'"]').click();
    click('add');
    const field=d.querySelectorAll('fieldset')[1];
    assert.equal(field.querySelector('input').value,'');
    assert.equal(field.querySelector('select').value,'');
    field.querySelector('input').value='Income';
    click('up-1');
    assert.equal(d.querySelector('input').value,'Income');
    assert.equal(d.querySelectorAll('select')[1].name,'fields[1].accountId');
    assert.equal(d.querySelectorAll('select')[1].value,'2');
    click('remove-0');
    assert.equal(d.querySelector('input').value,'Receivable');
    assert.equal(d.querySelector('select').name,'fields[0].accountId');
    assert.equal(d.querySelector('button[value="remove-0"]').hidden,true);
    for(let i=0;i<31;i++)click('add');
    assert.equal(d.querySelector('button[value="add"]').hidden,true);
    assert.equal(new Set([...d.querySelectorAll('label')].map(label=>label.control.id)).size,64);
    w.close();
});

test('only confirmed assets can be main fees and new rows always start unmarked',()=>{
    const dom=new JSDOM('<form><section data-service-editor><fieldset data-service-field><span data-field-number></span>'
        +'<div class="fcms-field"><label for="account-0">Account</label><select name="fields[0].accountId" id="account-0">'
        +'<option value=""></option><option value="1" data-classification="ASSET" selected>Fee</option>'
        +'<option value="2" data-classification="INCOME">Income</option></select></div>'
        +['feeReceivable','mainFee'].map(n=>'<div class="fcms-field"><label for="'+n+'-0"><input type="checkbox" value="true" checked data-fee-flag="'+n+'" id="'+n+'-0" name="fields[0].'+n+'">'+n+'</label></div>').join('')
        +'</fieldset><button name="command" value="add">Add</button></section></form>',{runScripts:'outside-only'});
    const w=dom.window,d=w.document;
    w.eval(readFileSync('src/main/resources/static/js/service-fields.js','utf8'));
    const [fee,main]=d.querySelectorAll('input');
    assert.ok(fee.checked && main.checked && !main.disabled);
    d.querySelector('button').click();
    const second=d.querySelectorAll('fieldset')[1];
    for(const flag of second.querySelectorAll('input')){
        assert.equal(flag.checked,false);
        assert.equal(flag.disabled,true);
        assert.equal(flag.value,'true');
        assert.ok(flag.name.startsWith('fields[1]'));
        assert.equal(flag.labels[0].control,flag);
    }
    fee.click();
    assert.ok(main.disabled && !main.checked);
    fee.click();main.click();
    const choice=d.querySelector('select');
    choice.value='2';choice.dispatchEvent(new w.Event('change',{bubbles:true}));
    assert.ok(!fee.checked && fee.disabled && !main.checked && main.disabled);
    choice.value='1';choice.dispatchEvent(new w.Event('change',{bubbles:true}));
    assert.ok(!fee.checked && !fee.disabled && main.disabled);
    w.close();
});
