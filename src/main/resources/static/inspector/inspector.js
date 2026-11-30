(function () {
  'use strict';

  var TIER_ORDER = ['T3', 'T2', 'T1'];
  var TIER_CEILINGS = { T3: 8.0, T2: 4.0, T1: 1.5 };
  var TIER_BASE_WEIGHTS = { T3: 5.0, T2: 2.5, T1: 1.0 };

  var state = {
    tier: 'all',
    query: '',
    loading: false,
    entities: [],
    error: null
  };

  var els = {};

  function byId(id) {
    return document.getElementById(id);
  }

  function cacheElements() {
    els.form = byId('inspector-controls');
    els.tierFilter = byId('tier-filter');
    els.search = byId('entity-search');
    els.refresh = byId('refresh-button');
    els.status = byId('status-region');
    els.errorRegion = byId('error-region');
    els.errorMessage = byId('error-message');
    els.retry = byId('retry-button');
    els.skeleton = byId('skeleton');
    els.tiers = byId('tiers');
  }

  function formatWeight(value) {
    var num = typeof value === 'number' ? value : Number(value);
    if (!isFinite(num)) {
      return '\u2014';
    }
    return num.toFixed(2);
  }

  function computeEffectiveWeight(entity) {
    var base = typeof entity.baseWeight === 'number'
      ? entity.baseWeight
      : TIER_BASE_WEIGHTS[entity.tier];
    var ceiling = TIER_CEILINGS[entity.tier];
    var raw = typeof entity.effectiveWeight === 'number'
      ? entity.effectiveWeight
      : base;
    if (typeof ceiling === 'number' && raw > ceiling) {
      return ceiling;
    }
    return raw;
  }

  function setStatus(message) {
    els.status.textContent = message || '';
  }

  function showSkeleton() {
    els.skeleton.hidden = false;
    els.tiers.hidden = true;
  }

  function hideSkeleton() {
    els.skeleton.hidden = true;
    els.tiers.hidden = false;
  }

  function showError(message) {
    els.errorMessage.textContent = message;
    els.errorRegion.hidden = false;
  }

  function clearError() {
    els.errorRegion.hidden = true;
    els.errorMessage.textContent = '';
  }

  function renderEmpty(message) {
    els.tiers.textContent = '';
    var p = document.createElement('p');
    p.className = 'empty-state';
    p.textContent = message;
    els.tiers.appendChild(p);
  }

  function renderTierGroup(tier, entities) {
    var group = document.createElement('section');
    group.className = 'tier-group';
    group.setAttribute('aria-labelledby', 'tier-heading-' + tier);

    var heading = document.createElement('h2');
    heading.className = 'tier-heading';
    heading.id = 'tier-heading-' + tier;

    var badge = document.createElement('span');
    badge.className = 'tier-badge';
    badge.setAttribute('data-tier', tier);
    badge.textContent = tier;

    var ceiling = document.createElement('span');
    ceiling.className = 'tier-ceiling';
    ceiling.textContent = 'Ceiling ' + formatWeight(TIER_CEILINGS[tier]);

    heading.appendChild(badge);
    heading.appendChild(ceiling);
    group.appendChild(heading);

    var list = document.createElement('ul');
    list.className = 'entity-list';

    entities.forEach(function (entity) {
      var item = document.createElement('li');
      item.className = 'entity-row';

      var idSpan = document.createElement('span');
      idSpan.className = 'entity-id';
      idSpan.textContent = entity.id;

      var weightSpan = document.createElement('span');
      weightSpan.className = 'entity-weight';

      var weightLabel = document.createElement('span');
      weightLabel.className = 'entity-weight-label';
      weightLabel.textContent = 'Effective weight ';

      var weightValue = document.createElement('span');
      weightValue.textContent = formatWeight(computeEffectiveWeight(entity));

      weightSpan.appendChild(weightLabel);
      weightSpan.appendChild(weightValue);

      item.appendChild(idSpan);
      item.appendChild(weightSpan);
      list.appendChild(item);
    });

    group.appendChild(list);
    return group;
  }

  function render() {
    els.tiers.textContent = '';

    if (state.error) {
      return;
    }

    var visible = state.entities.filter(function (entity) {
      if (state.tier !== 'all' && entity.tier !== state.tier) {
        return false;
      }
      if (state.query) {
        return entity.id.toLowerCase().indexOf(state.query.toLowerCase()) !== -1;
      }
      return true;
    });

    if (visible.length === 0) {
      renderEmpty('No entities match the current filter.');
      return;
    }

    TIER_ORDER.forEach(function (tier) {
      var tierEntities = visible.filter(function (entity) {
        return entity.tier === tier;
      });
      if (tierEntities.length === 0) {
        return;
      }
      els.tiers.appendChild(renderTierGroup(tier, tierEntities));
    });
  }

  function buildDefaultEntities() {
    return [
      { id: 'ENT-001', tier: 'T3', baseWeight: 5.0, effectiveWeight: 5.0 },
      { id: 'ENT-002', tier: 'T3', baseWeight: 5.0, effectiveWeight: 6.5 },
      { id: 'ENT-003', tier: 'T2', baseWeight: 2.5, effectiveWeight: 2.5 },
      { id: 'ENT-004', tier: 'T2', baseWeight: 2.5, effectiveWeight: 3.75 },
      { id: 'ENT-005', tier: 'T1', baseWeight: 1.0, effectiveWeight: 1.0 },
      { id: 'ENT-006', tier: 'T1', baseWeight: 1.0, effectiveWeight: 1.25 }
    ];
  }

  function loadEntities() {
    state.loading = true;
    state.error = null;
    clearError();
    showSkeleton();
    setStatus('Loading weight inspector\u2026');

    return new Promise(function (resolve) {
      window.setTimeout(function () {
        resolve(buildDefaultEntities());
      }, 250);
    })
      .then(function (entities) {
        state.entities = entities;
        state.loading = false;
        hideSkeleton();
        setStatus('Loaded ' + entities.length + ' entities.');
        render();
      })
      .catch(function () {
        state.loading = false;
        state.error = 'Unable to load weight data.';
        hideSkeleton();
        setStatus('');
        showError(state.error);
        render();
      });
  }

  function readControls() {
    state.tier = els.tierFilter.value || 'all';
    state.query = els.search.value.trim();
  }

  function restoreControls() {
    els.tierFilter.value = state.tier;
    els.search.value = state.query;
  }

  function onSubmit(event) {
    event.preventDefault();
    readControls();
    loadEntities();
  }

  function onRetry() {
    restoreControls();
    loadEntities();
  }

  function init() {
    cacheElements();
    els.form.addEventListener('submit', onSubmit);
    els.retry.addEventListener('click', onRetry);
    els.tierFilter.addEventListener('change', function () {
      readControls();
      render();
    });
    els.search.addEventListener('input', function () {
      readControls();
      render();
    });
    loadEntities();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
