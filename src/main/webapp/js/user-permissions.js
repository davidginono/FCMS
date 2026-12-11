(() => {
    'use strict';
    const ready = window.WorkspaceNavigation?.onReady || (callback => window.addEventListener('load', callback, {once:true}));

    function initMatrix(matrix) {
        if (!matrix || !window.ResourceTable?.setPage) return;
        const rows = [...matrix.querySelectorAll('[data-claim-row]')];
        const search = matrix.querySelector('[data-access-search]');
        const headers = [...matrix.querySelectorAll('[data-access-sort]')];
        const body = matrix.querySelector('tbody');
        const count = matrix.querySelector('[data-access-count]');
        const empty = matrix.querySelector('[data-access-empty]');
        const language = document.documentElement.lang || 'en';
        const collator = new Intl.Collator(language, {numeric:true, sensitivity:'base'});
        const formatter = new Intl.NumberFormat(language);
        const normalize = value => value.normalize('NFKD').replace(/\p{M}/gu, '')
            .toLocaleLowerCase(language).replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
        const assigned = new Set(rows.filter(row => row.querySelector('[data-role-permission]:checked')));
        const searchable = new Map(rows.map(row => [row, {
            label: normalize(row.cells[0].textContent),
            claims: normalize([row.dataset.claimKey, ...[...row.querySelectorAll('[data-role-permission]')].map(input => input.value)].join(' ')),
        }]));
        let page = 0, size = Number(matrix.dataset.tablePageSize) || 10;
        let sort = headers[0], descending = false, assignedFirst = true;

        function render() {
            const query = normalize(search.value), terms = query.split(' ');
            const claimSearch = /[._]/.test(search.value);
            const relevance = new Map();
            const matches = rows.filter(row => {
                const text = searchable.get(row)[claimSearch ? 'claims' : 'label'];
                if (query && !terms.every(term => text.split(' ').some(word => word.startsWith(term)))) return false;
                relevance.set(row, !query || text === query ? 0 : text.startsWith(query) ? 1 : text.includes(query) ? 2 : 3);
                return true;
            });
            const actionValue = row => {
                const grant = row.cells[sort.cellIndex].querySelector('[data-role-permission]');
                return grant?.checked ? 2 : grant ? 1 : 0;
            };
            matches.sort((a, b) => {
                const rank = relevance.get(a) - relevance.get(b);
                if (rank) return rank;
                if (!query && assignedFirst) {
                    const order = Number(assigned.has(b)) - Number(assigned.has(a));
                    if (order) return order;
                }
                const order = sort.dataset.accessSort === 'claim'
                    ? collator.compare(a.cells[0].textContent.trim(), b.cells[0].textContent.trim())
                    : actionValue(a) - actionValue(b);
                return (descending ? -order : order) || collator.compare(a.dataset.claimKey, b.dataset.claimKey);
            });
            const totalPages = Math.max(1, Math.ceil(matches.length / size));
            page = Math.max(0, Math.min(page, totalPages - 1));
            const visible = new Set(matches.slice(page * size, (page + 1) * size));
            rows.forEach(row => row.hidden = !visible.has(row));
            // Move existing rows within the form so grants from every page remain successful controls.
            const matching = new Set(matches);
            const current = [...body.rows].filter(row => matching.has(row));
            if (matches.some((row, index) => row !== current[index])) body.append(...matches);
            count.textContent = '(' + formatter.format(matches.length) + ')';
            empty.hidden = matches.length > 0;
            headers.forEach(header => header.setAttribute('aria-sort', header === sort && !(assignedFirst && !query)
                ? descending ? 'descending' : 'ascending' : 'none'));
            window.ResourceTable.setPage(matrix, {page, hasNext:page + 1 < totalPages, totalPages, loading:false});
        }

        headers.forEach(header => {
            const label = header.textContent.trim(), button = document.createElement('button');
            button.type = 'button';
            button.className = 'access-matrix-sort';
            button.append(document.createTextNode(label));
            button.insertAdjacentHTML('beforeend', '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M8 11L12 5H4L8 11Z"/></svg>');
            button.addEventListener('click', () => {
                assignedFirst = false;
                descending = sort === header && !descending;
                sort = header;
                page = 0;
                render();
            });
            header.replaceChildren(button);
        });
        search.addEventListener('input', () => { page = 0; render(); });
        search.addEventListener('keydown', event => { if (event.key === 'Enter') event.preventDefault(); });
        matrix.addEventListener('resource-table:page', event => { page = event.detail.page; render(); });
        matrix.addEventListener('resource-table:page-size', event => { size = event.detail.size; page = 0; render(); });
        render();
        return render;
    }

    ready(() => {
        const form = document.querySelector('[data-user-permissions]');
        if (!form || form.dataset.permissionsReady) return;
        form.dataset.permissionsReady = 'true';
        const role = form.querySelector('#roleId');
        const permissions = [...form.querySelectorAll('[data-role-permission]')];
        const defaults = () => new Set((role.options[role.selectedIndex]?.dataset.defaultClaims || '').split(/\s+/).filter(Boolean));
        let additions, exclusions, resetting = false;
        const capture = () => {
            const inherited = defaults();
            additions = new Set(permissions.filter(input => input.checked && !inherited.has(input.value)).map(input => input.value));
            exclusions = new Set(permissions.filter(input => !input.checked && inherited.has(input.value)).map(input => input.value));
        };
        const sync = () => {
            const inherited = defaults();
            permissions.forEach(input => {
                input.checked = !exclusions.has(input.value) && (inherited.has(input.value) || additions.has(input.value));
            });
        };
        permissions.forEach(input => input.addEventListener('change', () => {
            if (input.checked) {
                exclusions.delete(input.value);
                if (!defaults().has(input.value)) additions.add(input.value);
            } else {
                additions.delete(input.value);
                exclusions.add(input.value);
            }
        }));
        const refreshMatrix = initMatrix(form.querySelector('[data-access-matrix]'));
        role.addEventListener('change', () => {
            if (resetting) return;
            sync();
            refreshMatrix?.();
        });
        form.querySelector('[data-restore-default-claims]')?.addEventListener('click', () => {
            const inherited = defaults();
            permissions.forEach(input => input.checked = inherited.has(input.value));
            capture();
            refreshMatrix?.();
        });
        form.addEventListener('reset', () => {
            resetting = true;
            queueMicrotask(() => {capture(); refreshMatrix?.(); resetting = false;});
        });
        capture();
    });
})();
