(() => {
    function init() {
        const root = document.querySelector('[data-service-detail]');
        if (!root || location.hash) return;
        const params = new URLSearchParams(location.search);
        if (['page', 'search', 'sort', 'size'].some(key => params.has(key))) {
            root.querySelector('#subledgers-tab')?.click();
        }
    }
    if (window.WorkspaceNavigation) window.WorkspaceNavigation.onReady(init);
    else init();
})();
