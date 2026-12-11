(() => {
    function init() {
        const editor = document.querySelector('[data-service-editor]');
        if (!editor || editor.dataset.initialized) return;
        editor.dataset.initialized = 'true';
        const rows = () => [...editor.querySelectorAll('[data-service-field]')];
        const add = editor.querySelector('button[value=add]');
        editor.querySelectorAll('button[name=command]').forEach(button => button.type = 'button');
        const source = rows()[0].cloneNode(true);
        source.querySelectorAll('.neo-select').forEach(wrapper => wrapper.replaceWith(wrapper.querySelector('select')));
        source.querySelectorAll('.fcms-error,.fcms-alert').forEach(node => node.remove());
        source.querySelectorAll('input,select').forEach(node => {
            if (node.type === 'checkbox') {
                node.checked = node.defaultChecked = false;
                node.disabled = false;
            } else node.value = '';
            if (node.tagName === 'SELECT') {
                for (const option of node.options) option.defaultSelected = option.value === '';
            } else if (node.type !== 'checkbox') node.defaultValue = '';
            node.removeAttribute('data-neo-enhanced');
            node.removeAttribute('data-fcms-choice-ready');
            node.removeAttribute('aria-describedby');
            node.removeAttribute('aria-invalid');
            node.removeAttribute('aria-hidden');
            node.removeAttribute('tabindex');
            node.classList.remove('neo-select-native');
        });
        function classify(row, changed) {
            const account = row.querySelector('select[name$=".accountId"]');
            const fee = row.querySelector('[data-fee-flag=feeReceivable]');
            const main = row.querySelector('[data-fee-flag=mainFee]');
            if (!account || !fee || !main) return;
            const type = account.selectedOptions[0]?.dataset.classification || '';
            const output = row.querySelector('[data-field-class]');
            if (output) output.textContent = output.dataset[type.toLowerCase()] || '—';
            fee.disabled = type !== 'ASSET';
            if (changed === account || fee.disabled) fee.checked = false;
            main.disabled = !fee.checked;
            if (main.disabled) main.checked = false;
        }
        editor.addEventListener('change', event => {
            const row = event.target.closest('[data-service-field]');
            if (row) classify(row, event.target);
        });
        let serial = 32;
        function sync() {
            const all = rows();
            all.forEach((row, index) => {
                classify(row);
                row.querySelector('[data-field-number]').textContent = index + 1;
                row.querySelectorAll('input[name],select[name]').forEach(input => {
                    input.name = input.name.replace(/^fields\[\d+\]/,'fields[' + index + ']');
                });
                row.querySelectorAll('button[name=command]').forEach(button => {
                    const action = button.value.split('-')[0];
                    button.value = action + '-' + index;
                    button.hidden = action === 'up' ? index === 0 : action === 'down' ? index === all.length - 1 : all.length === 1;
                });
            });
            add.hidden = all.length >= 32;
        }
        editor.addEventListener('click', event => {
            const button = event.target.closest('button[name=command]');
            if (!button || button.hidden) return;
            event.preventDefault();
            const row = button.closest('[data-service-field]');
            const action = button.value.split('-')[0];
            let focus = row;
            if (action === 'add' && rows().length < 32) {
                focus = source.cloneNode(true);
                const id = ++serial;
                focus.querySelectorAll('input[id],select[id],output[id]').forEach(control => {
                    const label = control.closest('.fcms-field').querySelector('label');
                    label.htmlFor = control.id = control.id.replace(/-\d+$/, '-' + id);
                });
                add.before(focus);
            } else if (action === 'remove' && rows().length > 1) {
                focus = row.nextElementSibling === add ? row.previousElementSibling : row.nextElementSibling;
                row.remove();
            } else if (action === 'up') {
                row.previousElementSibling.before(row);
            } else if (action === 'down') {
                row.nextElementSibling.after(row);
            } else return;
            sync();
            window.refreshEnhancedSelects?.(focus);
            window.FcmsChoices?.init(focus);
            focus.querySelector('input')?.focus();
            editor.dispatchEvent(new Event('change',{bubbles:true}));
        });
        sync();
    }
    if (window.WorkspaceNavigation) window.WorkspaceNavigation.onReady(init);
    else init();
})();