(function () {
    'use strict';

    var TERMINAL = ['COMPLETED', 'PARTIAL', 'FAILED'];
    var START_DELAY = 3000;
    var MAX_DELAY = 15000;
    var MAX_TOTAL_MS = 30 * 60 * 1000;

    var LABELS = {
        QUEUED: 'The scan is queued. No decision is available yet.',
        RUNNING: 'The scan is running. No decision is available yet.'
    };

    /**
     * Polls the status endpoint while a scan is queued or running and reloads the page when the scan
     * reaches a final state. Only text is written to the page, always with textContent.
     */
    function initPoller(box) {
        var url = box.getAttribute('data-status-url');
        var current = box.getAttribute('data-current-status');
        var message = box.querySelector('[data-status-text]');
        var errorBox = box.querySelector('[data-status-error]');
        if (!url || !window.DevGuard) {
            return;
        }
        var delay = START_DELAY;
        var begun = Date.now();
        var stopped = false;

        function say(text) {
            if (message) {
                message.textContent = text;
            }
        }

        function fail(text) {
            if (errorBox) {
                errorBox.textContent = text;
            }
        }

        function schedule() {
            if (!stopped) {
                window.setTimeout(poll, delay);
            }
        }

        function poll() {
            if (document.hidden) {
                schedule();
                return;
            }
            if (Date.now() - begun > MAX_TOTAL_MS) {
                stopped = true;
                say('This scan is taking longer than expected. Reload the page to check again.');
                return;
            }
            window.DevGuard.fetchJson(url).then(function (data) {
                fail('');
                var next = data && (data.status || data.state);
                next = typeof next === 'string' ? next.toUpperCase() : null;
                if (next && TERMINAL.indexOf(next) !== -1) {
                    stopped = true;
                    say('The scan finished. Loading the report.');
                    window.location.reload();
                    return;
                }
                if (next && next !== current && LABELS[next]) {
                    current = next;
                    say(LABELS[next]);
                }
                delay = START_DELAY;
                schedule();
            }).catch(function (error) {
                if (error && error.status === 401) {
                    stopped = true;
                    fail('Your session has expired. Sign in again to see the result.');
                    return;
                }
                if (error && (error.status === 403 || error.status === 404)) {
                    stopped = true;
                    fail('This scan is no longer available.');
                    return;
                }
                fail('Could not check the scan status. Trying again.');
                delay = Math.min(delay * 2, MAX_DELAY);
                schedule();
            });
        }

        schedule();
    }

    function startMessage(status, code) {
        if (status === 409 || code === 'ANALYSIS_ALREADY_ACTIVE') {
            return 'A scan is already queued or running for this project.';
        }
        if (status === 403) {
            return 'You do not have permission to run scans for this project.';
        }
        if (status === 401) {
            return 'Your session has expired. Sign in again to run a scan.';
        }
        if (status === 429) {
            return 'Too many scans are queued right now. Try again in a few minutes.';
        }
        return 'The scan could not be started. Try again.';
    }

    function scanIdFrom(response, body) {
        var location = response.headers.get('Location');
        var match = location && /\/(\d+)\/?$/.exec(location);
        var id = match ? match[1] : body && (body.id || body.analysisId);
        return /^\d+$/.test(String(id)) ? String(id) : null;
    }

    /** Starts a scan through the JSON API. The CSRF header comes from the page meta tags. */
    function initStart(button) {
        var url = button.getAttribute('data-start-url');
        var note = button.parentElement.querySelector('[data-scan-message]');
        if (!url || !window.DevGuard) {
            return;
        }

        function say(text) {
            if (note) {
                note.textContent = text;
            }
        }

        button.addEventListener('click', function () {
            button.disabled = true;
            say('Starting the scan.');
            var headers = Object.assign({ Accept: 'application/json' }, window.DevGuard.csrfHeaders());
            fetch(url, { method: 'POST', credentials: 'same-origin', headers: headers })
                .then(function (response) {
                    return response.json().catch(function () {
                        return null;
                    }).then(function (body) {
                        if (response.ok) {
                            var id = scanIdFrom(response, body);
                            if (id) {
                                window.location.assign('/analyses/' + id + '/report');
                                return;
                            }
                            say('The scan was started. Open the scan history to follow it.');
                        } else {
                            say(startMessage(response.status, body && body.code));
                        }
                        button.disabled = false;
                    });
                })
                .catch(function () {
                    say('Could not reach the server. Try again.');
                    button.disabled = false;
                });
        });
    }

    var poller = document.querySelector('[data-analysis-status]');
    if (poller) {
        initPoller(poller);
    }
    document.querySelectorAll('[data-start-scan]').forEach(initStart);
})();
