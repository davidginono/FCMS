(() => {
    'use strict';

    const labels = () => document.getElementById('fcms-detail-labels')?.dataset;
    const error = '[data-detail-error], [aria-invalid="true"], .fcms-error:not(:empty), [role="alert"]:not(:empty)';
    const copyIcon = '<svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" aria-hidden="true"><rect x="5" y="5" width="8" height="9" rx="1"/><path d="M10 3V2H3v9h1"/></svg>';

    function copyControls(scope) {
        const text = labels();
        if (!navigator.clipboard?.writeText || !text) return;
        scope.querySelectorAll('[data-detail-copy-value]').forEach(value => {
            if (!value.closest('.resource-detail, .resource-split-panel')) return;
            if (!value.textContent.trim() || value.previousElementSibling?.matches('.detail-copy')) return;
            const term = value.closest('dd')?.previousElementSibling?.textContent.trim();
            const name = term ? text.copy.replace('{0}', term) : text.copy.replace(' {0}', '');
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'detail-copy';
            button.setAttribute('aria-label', name);
            button.title = name;
            button.innerHTML = copyIcon;
            value.before(button);
            const result = document.createElement('span');
            result.className = 'detail-copy-result sr-only';
            result.setAttribute('role', 'status');
            value.after(result);
            button.addEventListener('click', async () => {
                result.textContent = '';
                try {
                    await navigator.clipboard.writeText(value.textContent.trim());
                    result.textContent = text.copied;
                } catch {
                    result.textContent = text.copyFailed;
                }
            });
        });
    }

    function hashTarget() {
        try {
            return document.getElementById(decodeURIComponent(location.hash.slice(1)));
        } catch {
            return null;
        }
    }

    function detailTabs(group) {
        if (group.dataset.detailReady || !labels()) return;
        const panels = [...group.querySelectorAll(':scope > [data-detail-panel]')];
        if (panels.length < 2) return;
        group.dataset.detailReady = 'true';

        const tablist = document.createElement('div');
        tablist.className = 'detail-tabs';
        tablist.setAttribute('role', 'tablist');
        tablist.setAttribute('aria-label', labels().sections);
        const tabs = panels.map(panel => {
            const tab = document.createElement('button');
            tab.type = 'button';
            tab.id = panel.id + '-tab';
            tab.textContent = panel.dataset.detailPanel;
            tab.setAttribute('role', 'tab');
            tab.setAttribute('aria-controls', panel.id);
            panel.setAttribute('role', 'tabpanel');
            panel.setAttribute('aria-labelledby', tab.id);
            panel.tabIndex = 0;
            tablist.append(tab);
            return tab;
        });
        group.prepend(tablist);

        function activate(index, {focus = false, sync = false} = {}) {
            tabs.forEach((tab, position) => {
                const selected = position === index;
                tab.setAttribute('aria-selected', String(selected));
                tab.tabIndex = selected ? 0 : -1;
                panels[position].hidden = !selected;
            });
            if (sync && location.hash !== '#' + panels[index].id) {
                const url = new URL(location.href);
                url.hash = panels[index].id;
                history.replaceState(history.state, '', url);
            }
            if (focus) tabs[index].focus();
        }

        function linkedPanel() {
            const target = hashTarget();
            return target ? panels.findIndex(panel => panel.contains(target)) : -1;
        }

        tabs.forEach((tab, index) => {
            tab.addEventListener('click', () => activate(index, {sync: true}));
            tab.addEventListener('keydown', event => {
                let next;
                switch (event.key) {
                    case 'ArrowLeft': next = (index + tabs.length - 1) % tabs.length; break;
                    case 'ArrowRight': next = (index + 1) % tabs.length; break;
                    case 'Home': next = 0; break;
                    case 'End': next = tabs.length - 1; break;
                    default: return;
                }
                event.preventDefault();
                activate(next, {focus: true, sync: true});
            });
        });

        group.addEventListener('invalid', event => {
            const index = panels.findIndex(panel => panel.contains(event.target));
            if (index >= 0 && panels[index].hidden) activate(index, {sync: true});
        }, true);
        window.addEventListener('hashchange', () => {
            const index = linkedPanel();
            if (index >= 0) activate(index);
        });

        const invalid = panels.findIndex(panel => panel.querySelector(error));
        const linked = linkedPanel();
        activate(invalid >= 0 ? invalid : Math.max(0, linked), {sync: invalid >= 0 && invalid !== linked});
    }

    function groupHeaderActions(scope) {
        const template = document.getElementById('fcms-header-actions');
        scope.querySelectorAll('.app-page-header > .app-actions').forEach(bar => {
            const controls = [...bar.children].filter(item => item.matches('.app-btn.btn-neutral') ||
                (item.matches('form') && item.querySelector('.app-btn.btn-neutral') && !item.querySelector('.btn-launch')));
            let disclosure = bar.querySelector(':scope > [data-detail-actions]');
            if (!controls.length || (!disclosure && controls.length < 2)) return;
            if (!disclosure) {
                disclosure = template?.content.firstElementChild?.cloneNode(true);
                if (!disclosure) return;
                controls[0].before(disclosure);
            }
            // Move whole forms so CSRF, action URLs and submit behavior stay intact.
            disclosure.querySelector('.detail-action-list').prepend(...controls);
        });
    }

    function actions(scope) {
        groupHeaderActions(scope);
        scope.querySelectorAll('[data-detail-actions]').forEach(disclosure => {
            if (disclosure.dataset.actionsReady) return;
            disclosure.dataset.actionsReady = 'true';
            const trigger = disclosure.querySelector('summary');
            disclosure.addEventListener('keydown', event => {
                if (event.key !== 'Escape' || !disclosure.open) return;
                event.preventDefault();
                disclosure.open = false;
                trigger.focus();
            });
            disclosure.addEventListener('focusout', event => {
                if (event.relatedTarget && !disclosure.contains(event.relatedTarget)) disclosure.open = false;
            });
            disclosure.addEventListener('click', event => {
                if (event.target.closest('.detail-action-list :is(a,button)')) {
                    queueMicrotask(() => {
                        if (!disclosure.isConnected) return;
                        disclosure.open = false;
                        if (disclosure.contains(document.activeElement)) trigger.focus();
                    });
                }
            });
            document.addEventListener('click', event => {
                if (disclosure.open && !disclosure.contains(event.target)) disclosure.open = false;
            });
        });
    }

    function init(scope = document) {
        copyControls(scope);
        actions(scope);
        scope.querySelectorAll('[data-detail-panels]').forEach(detailTabs);
    }

    document.addEventListener('workspace:report-navigated', () => actions(document));
    window.ConsoleResourceDetails = {init};
    if (window.WorkspaceNavigation) window.WorkspaceNavigation.onReady(() => init());
    else if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => init(), {once: true});
    else init();
})();
