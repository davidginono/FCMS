(() => {
    'use strict';

    function initialize() {
        const form = document.querySelector('[data-depreciation-form]');
        if (!form || form.dataset.depreciationReady) return;
        form.dataset.depreciationReady = 'true';
        const method = form.elements.method;
        const period = form.elements.periodId;
        const manual = form.querySelector('[data-depreciation-manual]');
        const inputs = [...form.querySelectorAll('[data-depreciation-method]')];

        function show(group, visible) {
            group.hidden = !visible;
            group.querySelectorAll('input').forEach(input => { input.disabled = !visible; });
        }

        function sync() {
            show(manual, !period.value);
            inputs.forEach(group => show(group, group.dataset.depreciationMethod.split(' ').includes(method.value)));
        }

        method.addEventListener('change', sync);
        period.addEventListener('change', sync);
        sync();
        const error = form.querySelector('[aria-invalid="true"]:not([disabled]), [role="alert"][tabindex]');
        const enhancedChoice = error?.closest('.fcms-field')?.querySelector('.neo-select-button');
        const result = form.querySelector('[data-depreciation-usage-ready="true"] input')
            || document.getElementById('depreciation-schedule');
        (enhancedChoice || error || result)?.focus();
    }

    const ready = window.WorkspaceNavigation?.onReady || (callback => document.addEventListener('DOMContentLoaded', callback));
    ready(initialize);
})();
