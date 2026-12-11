(() => {
    // Load the authorized print document and let the browser preview it.
    let activeClientPrint;

    document.addEventListener('click', (event) => {
        const trigger = event.target.closest('a[data-client-print]');
        if (!trigger || event.defaultPrevented || event.button !== 0 ||
            event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        const register = trigger.closest('[data-resource-table], [data-report-print]');
        const error = register?.querySelector('[data-client-print-error]');
        if (!error) return;
        event.preventDefault();
        if (activeClientPrint?.loading && activeClientPrint.trigger === trigger) return;
        activeClientPrint?.cleanup();

        error.hidden = true;
        const fallbackMessage = error.dataset.defaultMessage ||= error.textContent.trim();
        const frame = document.createElement('iframe');
        frame.className = 'client-print-frame';
        frame.title = trigger.textContent.trim();
        frame.tabIndex = -1;
        frame.setAttribute('aria-hidden', 'true');
        const finishLoading = window.AppLoading?.action(trigger);
        let printWindow;

        function cleanup() {
            if (activeClientPrint !== job) return;
            activeClientPrint = undefined;
            clearTimeout(deadline);
            window.removeEventListener('pagehide', cleanup);
            window.removeEventListener('afterprint', finished);
            printWindow?.removeEventListener('afterprint', finished);
            finishLoading?.();
            frame.remove();
        }
        function finished() {
            cleanup();
            if (trigger.isConnected) trigger.focus();
        }
        function failed(message = fallbackMessage) {
            if (activeClientPrint !== job) return;
            cleanup();
            if (error.isConnected) {
                error.textContent = message;
                error.hidden = false;
            }
        }

        const job = {trigger, loading: true, cleanup};
        activeClientPrint = job;
        const deadline = setTimeout(failed, 30_000);
        window.addEventListener('pagehide', cleanup, {once: true});
        frame.addEventListener('load', () => {
            if (!trigger.isConnected) {
                cleanup();
                return;
            }
            try {
                const document = frame.contentDocument;
                if (!document?.body?.hasAttribute('data-client-print-ready')) {
                    failed(document?.querySelector('[data-client-print-issue]')?.textContent.trim());
                    return;
                }
                clearTimeout(deadline);
                job.loading = false;
                finishLoading?.();
                printWindow = frame.contentWindow;
                printWindow.addEventListener('afterprint', finished, {once: true});
                window.addEventListener('afterprint', finished, {once: true});
                printWindow.print();
            } catch {
                failed();
            }
        }, {once: true});
        frame.src = trigger.href;
        register.append(frame);
    });
})();
