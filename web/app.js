/* Farma landing page — small progressive enhancements. No dependencies. */
(function () {
  'use strict';

  /* ------------------------------------------------------------------ *
   * 1. Mobile navigation
   * ------------------------------------------------------------------ */
  var navToggle = document.querySelector('.nav-toggle');
  var nav = document.getElementById('primary-nav');

  if (navToggle && nav) {
    var setNav = function (open) {
      nav.classList.toggle('is-open', open);
      navToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
      navToggle.setAttribute('aria-label', open ? 'Close menu' : 'Open menu');
    };

    navToggle.addEventListener('click', function () {
      setNav(!nav.classList.contains('is-open'));
    });

    nav.addEventListener('click', function (event) {
      if (event.target.closest('a')) setNav(false);
    });

    document.addEventListener('keydown', function (event) {
      if (event.key === 'Escape' && nav.classList.contains('is-open')) {
        setNav(false);
        navToggle.focus();
      }
    });

    document.addEventListener('click', function (event) {
      if (!nav.classList.contains('is-open')) return;
      if (!event.target.closest('.site-header')) setNav(false);
    });

    window.addEventListener('resize', function () {
      if (window.innerWidth > 1020) setNav(false);
    });
  }

  /* ------------------------------------------------------------------ *
   * 2. Copy the sample report text
   * ------------------------------------------------------------------ */
  var copyButton = document.getElementById('copy-report');
  var copyStatus = document.getElementById('copy-status');

  function legacyCopy(text) {
    var area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.top = '-1000px';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try { ok = document.execCommand('copy'); } catch (err) { ok = false; }
    document.body.removeChild(area);
    return ok;
  }

  if (copyButton && copyStatus) {
    var statusTimer = null;
    var reportText = function () {
      var targetId = copyButton.getAttribute('data-copy-target') || 'report-text';
      var target = document.getElementById(targetId);
      return target ? target.textContent.replace(/^\s+|\s+$/g, '') : '';
    };

    copyButton.addEventListener('click', function () {
      var text = reportText();
      if (!text) return;

      var done = function (ok) {
        copyStatus.textContent = ok
          ? 'Copied — paste it into WhatsApp or anywhere else.'
          : 'Could not copy automatically. Select the report text and copy it.';
        window.clearTimeout(statusTimer);
        statusTimer = window.setTimeout(function () { copyStatus.textContent = ''; }, 4000);
      };

      if (navigator.clipboard && window.isSecureContext) {
        navigator.clipboard.writeText(text).then(
          function () { done(true); },
          function () { done(legacyCopy(text)); }
        );
      } else {
        done(legacyCopy(text));
      }
    });
  }

  /* ------------------------------------------------------------------ *
   * 3. "Try the stepper" demo
   *    No. 3: opening 32 bags, reorder level 5 (+ / − 1, presets 0.5/1/2/5/30)
   * ------------------------------------------------------------------ */
  var demo = document.getElementById('stepper-demo');

  if (demo) {
    var OPENING = 32;
    var REORDER = 5;
    var MIN = 0;
    var MAX = 40;

    var valueEl = document.getElementById('demo-value');
    var leftEl = document.getElementById('demo-left');
    var unitEl = document.getElementById('demo-unit');
    var badgeEl = document.getElementById('demo-badge');
    var eqEl = document.getElementById('demo-eq');
    var fillEl = document.getElementById('demo-meter-fill');
    var minusBtn = document.getElementById('demo-minus');
    var plusBtn = document.getElementById('demo-plus');
    var presetBtns = Array.prototype.slice.call(demo.querySelectorAll('[data-preset]'));

    var value = 30;

    var round1 = function (n) { return Math.round(n * 10) / 10; };
    var fmt = function (n) {
      var rounded = round1(n);
      var text = Math.abs(rounded - Math.round(rounded)) < 0.001
        ? String(Math.abs(Math.round(rounded)))
        : Math.abs(rounded).toFixed(1);
      return rounded < 0 ? '\u2212' + text : text;
    };

    var render = function () {
      var left = round1(OPENING - value);

      valueEl.textContent = fmt(value).replace('\u2212', '-');
      leftEl.textContent = fmt(left);
      unitEl.textContent = Math.abs(left) === 1 ? 'bag' : 'bags';

      var low = left >= 0 && left <= REORDER;
      var negative = left < 0;

      badgeEl.className = 'badge ' + (negative ? 'badge--red' : low ? 'badge--amber' : 'badge--green');
      badgeEl.textContent = negative
        ? 'CHECK · negative stock'
        : low
          ? 'LOW · reorder at ' + REORDER
          : 'OK · above reorder level';

      fillEl.style.width = Math.min(value / OPENING, 1) * 100 + '%';
      fillEl.style.backgroundColor = negative ? 'var(--red)' : low ? '#D97706' : 'var(--crop)';

      eqEl.textContent = OPENING + ' opening \u2212 ' + fmt(value) + ' used = ' + fmt(left) + ' left';

      presetBtns.forEach(function (btn) {
        var preset = parseFloat(btn.getAttribute('data-preset'));
        btn.setAttribute('aria-pressed', preset === value ? 'true' : 'false');
      });
    };

    var setValue = function (next) {
      value = round1(Math.min(MAX, Math.max(MIN, next)));
      render();
    };

    if (minusBtn) minusBtn.addEventListener('click', function () { setValue(value - 1); });
    if (plusBtn) plusBtn.addEventListener('click', function () { setValue(value + 1); });

    presetBtns.forEach(function (btn) {
      btn.addEventListener('click', function () {
        setValue(parseFloat(btn.getAttribute('data-preset')));
      });
    });

    render();
  }
})();
