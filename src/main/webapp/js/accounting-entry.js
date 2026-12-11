/* Microfinance voucher rows and split entries; the shared form owner handles POSTs. */
(() => {
    'use strict';
    const ready=window.WorkspaceNavigation?.onReady || (fn=>document.addEventListener('DOMContentLoaded',fn,{once:true}));
    const refresh=root=>{window.refreshEnhancedSelects?.(root);window.FcmsChoices?.init(root);};
    let serial=1000;
    function cleanClone(row) {
        const copy=row.cloneNode(true);
        copy.querySelectorAll('.neo-select').forEach(wrapper=>{
            const select=wrapper.querySelector('select'); if(!select){wrapper.remove();return;}
            select.removeAttribute('data-neo-enhanced'); select.removeAttribute('data-fcms-choice-ready');
            select.removeAttribute('aria-hidden');select.removeAttribute('tabindex');select.classList.remove('neo-select-native');wrapper.replaceWith(select);
        });
        copy.querySelector('[data-split-list]')?.replaceChildren();
        copy.querySelectorAll('input[type="hidden"]:not([data-voucher-amount])').forEach(input=>input.removeAttribute('id'));
        const identity=String(++serial);
        copy.querySelectorAll('[id],[for],[aria-labelledby]').forEach(node=>{for(const attribute of ['id','for','aria-labelledby'])if(node.hasAttribute(attribute))node.setAttribute(attribute,node.getAttribute(attribute).replace(/-\d+$/,'-'+identity));});
        if(copy.hasAttribute('aria-labelledby'))copy.setAttribute('aria-labelledby',copy.getAttribute('aria-labelledby').replace(/-\d+$/,'-'+identity));
        copy.querySelectorAll('.fcms-error,.fcms-alert').forEach(node=>node.remove());
        copy.querySelectorAll('[aria-describedby]').forEach(node=>node.removeAttribute('aria-describedby'));
        copy.querySelectorAll('input').forEach(input=>{input.value=input.name.endsWith('.component')?'TOTAL':'';input.removeAttribute('aria-invalid');});
        copy.querySelectorAll('select').forEach(select=>{select.selectedIndex=0;});
        return copy;
    }
    function renumber(container) {
        const rows=[...container.children];
        rows.forEach((row,index)=>{
            row.querySelectorAll('[name]').forEach(node=>node.name=node.name.replace(/\[\d+\]/,'['+index+']'));
            const mappingScope=row.querySelector('[data-configured-row]');if(mappingScope)mappingScope.dataset.errorScope='mapping-'+index;
            const entryScope=row.querySelector('[data-error-scope^=entries-]');if(entryScope)entryScope.dataset.errorScope='entries-'+index;
            row.querySelectorAll('[data-split-entry]').forEach((entry,e)=>entry.querySelectorAll('[name]').forEach(node=>node.name=node.name.replace(/\.entries\[\d+\]/,'.entries['+e+']')));
            const number=row.querySelector('[data-row-number]'); if(number)number.textContent=String(index+1);
            row.querySelector('[data-remove-voucher-row]').disabled=rows.length===1;
        });
    }
    ready(()=>{
        document.querySelectorAll('[data-voucher-form]').forEach(form=>{
            if(form.dataset.entryReady)return;form.dataset.entryReady='true';
            const container=form.querySelector('[data-voucher-rows]'),activity=form.querySelector('[data-voucher-activity]'),add=form.querySelector('[data-add-voucher-row]'),status=form.querySelector('[data-voucher-status]');
            const number=form.querySelector('[data-voucher-number]'),date=form.querySelector('[name=date]'),retry=form.querySelector('[data-number-retry]'),numberError=form.querySelector('[data-number-error]');
            const defaultActivity=()=>activity.value==='EQUITY'?'':activity.value;
            const petty=Boolean(form.querySelector('[data-petty-account]'));
            const rowActivity=row=>activity.value==='EQUITY'||petty?''
                :row.querySelector('[data-row-activity]')?.value||defaultActivity();
            const configured=row=>Boolean(rowActivity(row));
            let reservationController,reservationVersion=0;
            async function reserveNumber() {
                const version=++reservationVersion;reservationController?.abort();
                if(!date.value){number.replaceChildren();return;}
                const request=new AbortController();reservationController=request;
                number.setAttribute('aria-busy','true');number.setAttribute('aria-label',document.body.dataset.shellLoading);
                const spinner=window.AppLoading?.spinner('small');number.replaceChildren(...(spinner?[spinner]:[]));retry.hidden=true;numberError.hidden=true;
                const token=form.querySelector('input[name="_csrf"]');
                const body=new URLSearchParams({requestKey:form.querySelector('[name=requestKey]').value,date:date.value});if(token)body.set(token.name,token.value);
                const timeout=setTimeout(()=>request.abort(),10000);
                try {
                    const response=await fetch(form.dataset.voucherBase+'/number',{method:'POST',credentials:'same-origin',headers:{Accept:'application/json'},body,signal:request.signal});
                    if(!response.ok||response.redirected)throw new Error('number');const result=await response.json();
                    if(version===reservationVersion&&form.isConnected)number.textContent=result.number;
                }catch(error){if(version===reservationVersion&&form.isConnected){number.replaceChildren();numberError.hidden=false;retry.hidden=false;}}
                finally{clearTimeout(timeout);if(version===reservationVersion){number.setAttribute('aria-busy','false');number.removeAttribute('aria-label');}}
            }
            date.addEventListener('change',reserveNumber);retry.addEventListener('click',reserveNumber);window.addEventListener('pagehide',()=>reservationController?.abort(),{once:true});void reserveNumber();
            const cents=value=>{
                if(!/^(?:\d+(?:\.\d{0,2})?|\.\d{1,2})$/.test(value))return null;
                const [whole,fraction='']=value.split('.');return BigInt(whole)*100n+BigInt((fraction+'00').slice(0,2));
            };
            const locale=document.documentElement.lang==='sw'?'sw-TZ':'en-TZ';
            const wholeFormat=new Intl.NumberFormat(locale,{maximumFractionDigits:0});
            const decimal=new Intl.NumberFormat(locale).formatToParts(0.1).find(part=>part.type==='decimal').value;
            const money=value=>{
                const absolute=value<0n?-value:value;
                return (value<0n?'-':'')+wholeFormat.format(absolute/100n)+decimal+String(absolute%100n).padStart(2,'0');
            };
            const total=()=>{
                let value=0n;
                for(const row of container.children) {
                    const input=row.querySelector('[data-voucher-amount]');
                    let debits=0n,credits=0n,complete=true,valid=true;
                    if(configured(row)) {
                        const amount=cents(input.value);
                        debits=credits=amount??0n;
                        complete=amount!==null&&amount>0n&&input.validity.valid&&!!row.querySelector('[data-voucher-mapping]').value;
                        valid=!input.value||amount!==null;
                    } else {
                        let debitCount=0,creditCount=0;
                        row.querySelectorAll('[data-split-entry]').forEach(entry=>{
                            const control=entry.querySelector('[data-entry-field=amount]'),amount=cents(control.value);
                            const debit=entry.querySelector('[data-entry-field=side]').value==='DEBIT';
                            if(debit){debits+=amount??0n;debitCount++;}else{credits+=amount??0n;creditCount++;}
                            if(amount===null||amount<=0n||!control.validity.valid)complete=false;
                            if(control.value&&amount===null)valid=false;
                        });
                        complete=complete&&debitCount>0&&creditCount>0;
                        input.value=debits?String(debits/100n)+'.'+String(debits%100n).padStart(2,'0'):'';value+=debits;
                    }
                    if(configured(row))value+=debits;
                    const summary=row.querySelector('[data-transaction-balance]');
                    summary.hidden=false;
                    summary.querySelector('[data-transaction-debit]').textContent=valid?money(debits):'—';
                    summary.querySelector('[data-transaction-credit]').textContent=valid?money(credits):'—';
                    summary.querySelector('[data-transaction-difference]').textContent=valid?money(debits-credits):'—';
                    const state=!complete?'incomplete':debits===credits?'balanced':'unbalanced';
                    summary.dataset.balanceState=state;
                    summary.querySelector('[data-transaction-balance-status]').textContent=summary.dataset[state];
                }
                form.querySelector('[data-voucher-total]').textContent=money(value);
            };
            const sync=(changed)=>{
                const equity=activity.value==='EQUITY';
                form.querySelectorAll('[data-equity-only]').forEach(node=>{node.hidden=!equity;node.querySelectorAll('[data-equity-control]').forEach(control=>{control.disabled=!equity;control.required=equity;});});
                renumber(container);add.disabled=container.children.length>=50;
                const rows=[...container.children];
                const year=form.querySelector('[data-service-year]');
                if(year){year.hidden=!rows.some(row=>(year.dataset.annual||'').split(',').includes(rowActivity(row)) && configured(row));year.querySelector('select').disabled=year.hidden;}
                let count=0;
                for(const row of rows) {
                    const effective=rowActivity(row),manual=!effective;
                    const activityField=row.querySelector('[data-row-activity-field]');
                    if(activityField){
                        const select=activityField.querySelector('select');
                        activityField.hidden=equity||petty;
                        select.disabled=activityField.hidden;
                        const label=defaultActivity()?form.dataset.defaultActivity:form.dataset.manualActivity;
                        if(label)select.options[0].textContent=label;
                    }
                    const mappingField=row.querySelector('[data-configured-row]');
                    if(mappingField)mappingField.hidden=manual;
                    const mapping=row.querySelector('[data-voucher-mapping]');
                    const choiceUrl=form.dataset.voucherBase+'/choices?activityId='+encodeURIComponent(effective);
                    if(mapping.dataset.choiceUrl!==choiceUrl){
                        if(mapping.dataset.choiceUrl && mapping.dataset.choiceUrl.split('activityId=')[1]!==encodeURIComponent(effective)){
                            mapping.replaceChildren(new Option(form.dataset.chooseTransaction,''));
                            mapping.dispatchEvent(new Event('fcms:choices-reset'));
                        }
                        mapping.dataset.choiceUrl=choiceUrl;
                    }
                    mapping.disabled=manual;
                    const units=row.querySelector('[data-sms-unit-field]');
                    if(units){
                        units.hidden=manual||!(units.dataset.smsActivities||units.dataset.smsActivity||'').split(',').includes(effective);
                        const input=units.querySelector('input');
                        input.disabled=units.hidden;
                        if(!units.hidden&&!input.value)input.value='0';
                    }
                    const cash=row.querySelector('[data-cash-choice]');
                    if(cash) {
                        const side=form.dataset.kind==='RECEIPT'?'debit':'credit';
                        const choice=mapping.selectedOptions[0];
                        const selectable=!manual && choice?.dataset[side]===cash.dataset.group;
                        cash.hidden=!selectable;
                        const select=cash.querySelector('select');
                        select.disabled=!selectable;
                        select.required=selectable;
                        if(!selectable)select.value='';
                    }
                    const description=row.querySelector('[data-manual-description]');
                    if(description){description.hidden=!manual;description.querySelector('input').disabled=!manual;}
                    const manualFields=row.querySelector('[data-manual-row]');
                    manualFields.hidden=!manual;
                    manualFields.disabled=!manual;
                    manualFields.querySelectorAll('input,select,button').forEach(control=>control.disabled=!manual);
                    const amount=row.querySelector('[data-configured-amount]');
                    if(amount)amount.hidden=manual;
                    const input=row.querySelector('[data-voucher-amount]');
                    input.type=manual?'hidden':'number';
                    input.disabled=manual;
                    if(manual&&!row.querySelector('[data-split-entry]')) {
                        for(const side of ['DEBIT','CREDIT'])addEntry(row,side,'','',input.value);
                    }
                    const entries=[...row.querySelectorAll('[data-split-entry]')];
                    count+=manual?entries.length:2;
                    for(const side of ['DEBIT','CREDIT']){
                        const same=entries.filter(entry=>entry.querySelector('[data-entry-field=side]').value===side);
                        same.forEach(entry=>entry.querySelector('[data-remove-entry]').disabled=!manual||same.length<=1);
                    }
                    row.querySelectorAll('[data-add-entry]').forEach(button=>button.disabled=!manual||entries.length>=50);
                }
                if(count>=500)container.querySelectorAll('[data-add-entry]').forEach(button=>button.disabled=true);
                add.disabled=container.children.length>=50||count>498;
                if(changed)refresh(changed);total();
            };
            const clientCategory=form.querySelector('[data-voucher-client-category]');
            const client=form.querySelector('[data-voucher-client]');
            clientCategory?.addEventListener('change',()=>{
                client.dataset.choiceUrl=form.dataset.voucherBase+'/clients?category='+encodeURIComponent(clientCategory.value);
                client.replaceChildren(new Option('',''));
                client.dispatchEvent(new Event('fcms:choices-reset'));
                refresh(form);
            });
            const yearControl=form.querySelector('[name=financialYearId]');
            let balanceRequest;
            const displayBalances=async()=>{
                if(form.dataset.kind!=='RECEIPT'||!yearControl||!client)return;
                balanceRequest?.abort();
                const rows=[...container.querySelectorAll('[data-open-service-balance]')];
                const activityFor=node=>rowActivity(node.closest('[data-voucher-row]'));
                const ids=new Set(rows.map(activityFor).filter(Boolean));
                rows.forEach(node=>node.hidden=true);
                if(!ids.size||!client.value||!yearControl.value||!date.value)return;
                const request=new AbortController();
                balanceRequest=request;
                const params=new URLSearchParams({clientKey:client.value,financialYearId:yearControl.value,date:date.value});
                ids.forEach(id=>params.append('activityId',id));
                const timeout=setTimeout(()=>request.abort(),10000);
                try {
                    const response=await fetch(form.dataset.voucherBase+'/receivables?'+params,{signal:request.signal,headers:{Accept:'application/json'}});
                    if(!response.ok||response.redirected)return;
                    const balances=await response.json();
                    if(balanceRequest!==request||request.signal.aborted)return;
                    for(const node of rows){
                        const balance=balances[activityFor(node)];
                        if(!balance)continue;
                        node.querySelectorAll('[data-balance-value]').forEach(cell=>{
                            const raw=balance[cell.dataset.balanceValue];
                            const amount=cents(String(raw));
                            if(amount!==null)cell.textContent=money(amount);
                        });
                        node.hidden=false;
                    }
                }catch(error){ /* Native Update activity fields can recover unavailable choices. */ }
                finally{clearTimeout(timeout);}
            };
            form.addEventListener('change',event=>{
                if(event.target.matches('[data-voucher-client-category],[data-voucher-client],[data-voucher-activity],[data-row-activity],[name=financialYearId],[name=date]'))void displayBalances();
            });
            window.addEventListener('pagehide',()=>balanceRequest?.abort(),{once:true});
            activity.addEventListener('change',()=>sync(container));
            container.addEventListener('change',event=>{
                if (event.target.matches('[data-row-activity]')) {
                    sync(event.target.closest('[data-voucher-row]'));
                    return;
                }
                const choice=event.target.closest('[data-voucher-mapping]');if(!choice)return;
                const row=choice.closest('[data-voucher-row]'),[id,component]=choice.value.split(':');
                const mapping=row.querySelector('input[name$=".mappingId"]'), componentField=row.querySelector('input[name$=".component"]');
                sync(row);
                if(mapping)mapping.value=id||'';
                if(componentField)componentField.value=component||'TOTAL';
                refresh(form);
            });
            function addEntry(row,side,accountId='',label='',amount='') {
                const entry=form.querySelector('[data-voucher-entry-template]').content.firstElementChild.cloneNode(true),identity=String(++serial);
                const index=[...container.children].indexOf(row),entryIndex=row.querySelectorAll('[data-split-entry]').length;
                entry.querySelectorAll('[data-entry-field]').forEach(control=>{control.name='rows['+index+'].entries['+entryIndex+'].'+control.dataset.entryField;});
                entry.querySelector('[data-entry-field=side]').value=side;
                const select=entry.querySelector('select'),input=entry.querySelector('[data-entry-field=amount]');
                select.id='entry-account-'+identity;input.id='entry-amount-'+identity;
                entry.querySelector('[data-entry-account-label]').htmlFor=select.id;
                entry.querySelector('[data-entry-account-label]').textContent=form.querySelector(side==='DEBIT'?'[data-debit-label]':'[data-credit-label]').textContent;
                entry.querySelector('[data-entry-amount-label]').htmlFor=input.id;
                const money=form.dataset.kind==='RECEIPT'?side==='DEBIT':form.dataset.kind==='PAYMENT'?side==='CREDIT':false;
                const petty=form.querySelector('[data-petty-account]');
                select.dataset.choiceUrl=form.dataset.voucherBase+'/accounts?purpose='+(petty?(side==='DEBIT'?'EXPENSE':'PETTY'):form.dataset.kind==='JOURNAL'?'':money?'MONEY':'OTHER');
                if(petty&&side==='CREDIT'&&!accountId){accountId=petty.dataset.pettyAccount;label=petty.textContent;}
                if(accountId)select.add(new Option(label,accountId,true,true));input.value=amount;
                row.querySelector('[data-split-list]').append(entry);
                return entry;
            }
            container.addEventListener('click',event=>{
                const button=event.target.closest('[data-add-entry]');
                if(button&&!button.disabled){
                    const row=button.closest('[data-voucher-row]');
                    const entry=addEntry(row,button.dataset.addEntry);sync(row);entry.querySelector('select').closest('.neo-select')?.querySelector('button')?.focus();form.dispatchEvent(new Event('input',{bubbles:true}));return;
                }
                const remove=event.target.closest('[data-remove-entry]');
                if(remove&&!remove.disabled){const row=remove.closest('[data-voucher-row]');remove.closest('[data-split-entry]').remove();sync();row.querySelector('[data-add-entry]').focus();form.dispatchEvent(new Event('input',{bubbles:true}));}
            });
            add.addEventListener('click',()=>{
                if(container.children.length>=50){status.textContent=form.dataset.rowLimit;return;}
                const row=cleanClone(container.firstElementChild);container.append(row);sync(row);
                const select=row.querySelector('[data-row-activity]:not(:disabled)');
                const focus=select?.closest('.neo-select')?.querySelector('button')||select||row.querySelector('input:not([type=hidden]):not(:disabled)');
                focus?.focus();
                form.dispatchEvent(new Event('input',{bubbles:true}));void displayBalances();
            });
            container.addEventListener('click',event=>{const button=event.target.closest('[data-remove-voucher-row]');if(!button||container.children.length<=1)return;button.closest('[data-voucher-row]').remove();sync();add.focus();form.dispatchEvent(new Event('input',{bubbles:true}));void displayBalances();});
            form.addEventListener('input',()=>{form.querySelector('[data-voucher-preview]')?.remove();total();});
            form.addEventListener('change',()=>{form.querySelector('[data-voucher-preview]')?.remove();total();});sync(container);
        });
    });
})();
