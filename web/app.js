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
   * 2. Copy the sample daily report text
   *    Copies exactly what is inside the <pre id="report-text"> sample.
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
})();
