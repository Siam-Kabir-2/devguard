(function () {
    'use strict';

    function meta(name) {
        var element = document.querySelector('meta[name="' + name + '"]');
        return element ? element.getAttribute('content') : null;
    }

    /**
     * Shared helpers for pages that call the JSON API. Write requests carry the CSRF token
     * from the page meta tags. Callers must render responses with textContent, never innerHTML.
     */
    var DevGuard = {
        csrfHeaders: function () {
            var token = meta('_csrf');
            var header = meta('_csrf_header');
            var headers = {};
            if (token && header) {
                headers[header] = token;
            }
            return headers;
        },

        fetchJson: function (url, options) {
            var settings = Object.assign({ method: 'GET', credentials: 'same-origin' }, options || {});
            var headers = Object.assign({ Accept: 'application/json' }, settings.headers || {});
            if (settings.method !== 'GET' && settings.method !== 'HEAD') {
                Object.assign(headers, DevGuard.csrfHeaders());
            }
            settings.headers = headers;
            return fetch(url, settings).then(function (response) {
                if (response.status === 401) {
                    var expired = new Error('Your session has expired. Sign in again to continue.');
                    expired.status = 401;
                    throw expired;
                }
                if (!response.ok) {
                    var failed = new Error('The request failed (' + response.status + ').');
                    failed.status = response.status;
                    throw failed;
                }
                return response.status === 204 ? null : response.json();
            });
        }
    };
    window.DevGuard = DevGuard;

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (!(form instanceof HTMLFormElement)) {
            return;
        }
        var message = form.getAttribute('data-confirm');
        if (message && !window.confirm(message)) {
            event.preventDefault();
            return;
        }
        if (form.classList.contains('needs-validation') && !form.checkValidity()) {
            event.preventDefault();
            event.stopPropagation();
            form.classList.add('was-validated');
        }
    });
})();
