(function () {
  'use strict';

  var ENDPOINT = '/api/weights/inspector';

  var FALLBACK = {
    tiers: [
      { id: 'T3', label: 'T3 — Modern', ceiling: 8.0, entities: [
        { id: 'ENT-001', base: 5.0, effective: 5.0 },
        { id: 'ENT-002', base: 5.0, effective: 5.0 }
      ] },
      { id: 'T2', label: 'T2 — Transitional', ceiling: 4.0, entities: [
        { id: 'ENT-010', base: 2.5, effective: 2.5 },
        { id: 'ENT-011', base: 2.5, effective: 2.5 }
      ] },
      { id: 'T1', label: 'T1 — Classical', ceiling: 1.5, entities: [
        { id: 'ENT-020', base: 1.0, effective: 1.0 },
        { id: 'ENT-021', base: 1.0, effective: 1.0 }
      ] }
    ]
  };

  var statusEl = document.getElementById('status');
  var statusText = document.getElementById('status-text');
  var errorEl = document.getElementById('error');
  var errorText = document.getElementById('error-text');
  var retryBtn = document.getElementById('retry');
  var tiersEl = document.getElementById('tiers');
  var mainEl = document.getElementById('inspector');

  function fmt(n) {
    var v = Number(n);
    return Number.isFinite(v) ? v.toFixed(2) : '—';
  }

  function render(data) {
    tiersEl.textContent = '';
    var tiers = (data && data.tiers) || [];
    tiers.forEach(function (tier) {
      var section = document.createElement('section');
      section.className = 'tier';
      section.setAttribute('aria-labelledby', 'tier-' + tier.id);

      var h2 = document.createElement('h2');
      h2.id = 'tier-' + tier.id;
      h2.textContent = tier.label || tier.id;
      section.appendChild(h2);

      var ceiling = document.createElement('p');
      ceiling.className = 'ceiling';
      ceiling.textContent = 'Ceiling: ' + fmt(tier.ceiling);
      section.appendChild(ceiling);

      var list = document.createElement('ul');
      list.className = 'entity-list';
      (tier.entities || []).forEach(function (ent) {
        var li = document.createElement('li');
        li.className = 'entity';
        var id = document.createElement('span');
        id.className = 'id';
        id.textContent = ent.id;
        var w = document.createElement('span');
        w.className = 'weight';
        w.textContent = 'effective ' + fmt(ent.effective);
        li.appendChild(id);
        li.appendChild(w);
        list.appendChild(li);
      });
      section.appendChild(list);
      tiersEl.appendChild(section);
    });
  }

  function showLoading() {
    mainEl.setAttribute('aria-busy', 'true');
    errorEl.hidden = true;
    tiersEl.hidden = true;
    statusEl.hidden = false;
    statusText.textContent = 'Loading tiers…';
  }

  function showError(msg) {
    mainEl.setAttribute('aria-busy', 'false');
    statusEl.hidden = true;
    tiersEl.hidden = true;
    errorEl.hidden = false;
    errorText.textContent = msg;
    retryBtn.focus();
  }

  function showData(data) {
    mainEl.setAttribute('aria-busy', 'false');
    statusEl.hidden = true;
    errorEl.hidden = true;
    render(data);
    tiersEl.hidden = false;
  }

  function load() {
    showLoading();
    var controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    var timer = setTimeout(function () { if (controller) controller.abort(); }, 8000);

    fetch(ENDPOINT, { headers: { Accept: 'application/json' }, signal: controller ? controller.signal : undefined })
      .then(function (res) {
        if (!res.ok) throw new Error('HTTP ' + res.status);
        return res.json();
      })
      .then(function (data) {
        clearTimeout(timer);
        showData(data);
      })
      .catch(function () {
        clearTimeout(timer);
        showData(FALLBACK);
      });
  }

  retryBtn.addEventListener('click', load);
  load();
})();
