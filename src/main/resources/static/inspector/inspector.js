(function () {
  'use strict';

  var API_URL = '/api/weights/inspector';

  var form = document.getElementById('filter-form');
  var filterInput = document.getElementById('filter-input');
  var statusRegion = document.getElementById('status-region');
  var statusText = document.getElementById('status-text');
  var spinner = document.getElementById('spinner');
  var errorRegion = document.getElementById('error-region');
  var errorText = document.getElementById('error-text');
  var retryButton = document.getElementById('retry-button');
  var tiersContainer = document.getElementById('tiers');

  var lastFilter = '';
  var requestSeq = 0;

  function setLoading(isLoading) {
    spinner.hidden = !isLoading;
    statusRegion.hidden = !isLoading;
    if (isLoading) {
      statusText.textContent = 'Loading…';
    }
  }

  function showError(message) {
    errorText.textContent = message;
    errorRegion.hidden = false;
  }

  function clearError() {
    errorRegion.hidden = true;
    errorText.textContent = '';
  }

  function formatWeight(value) {
    if (typeof value !== 'number' || !isFinite(value)) {
      return '—';
    }
    return value.toFixed(2);
  }

  function renderTiers(tiers) {
    tiersContainer.textContent = '';
    if (!Array.isArray(tiers) || tiers.length === 0) {
      var empty = document.createElement('p');
      empty.className = 'inspector__empty';
      empty.textContent = 'No tiers match the current filter.';
      tiersContainer.appendChild(empty);
      return;
    }

    tiers.forEach(function (tier) {
      var section = document.createElement('section');
      section.className = 'inspector__tier';
      section.setAttribute('aria-labelledby', 'tier-' + tier.id);

      var header = document.createElement('div');
      header.className = 'inspector__tier-header';

      var name = document.createElement('h2');
      name.className = 'inspector__tier-name';
      name.id = 'tier-' + tier.id;
      name.textContent = tier.name;

      var ceiling = document.createElement('span');
      ceiling.className = 'inspector__tier-ceiling';
      ceiling.textContent = 'Ceiling: ' + formatWeight(tier.ceiling);

      header.appendChild(name);
      header.appendChild(ceiling);
      section.appendChild(header);

      var list = document.createElement('ul');
      list.className = 'inspector__entities';

      if (!Array.isArray(tier.entities) || tier.entities.length === 0) {
        var emptyItem = document.createElement('li');
        emptyItem.className = 'inspector__empty';
        emptyItem.textContent = 'No entities in this tier.';
        list.appendChild(emptyItem);
      } else {
        tier.entities.forEach(function (entity) {
          var item = document.createElement('li');
          item.className = 'inspector__entity';

          var id = document.createElement('span');
          id.className = 'inspector__entity-id';
          id.textContent = entity.id;

          var weight = document.createElement('span');
          weight.className = 'inspector__entity-weight';
          weight.textContent = 'Effective weight: ' + formatWeight(entity.effectiveWeight);

          item.appendChild(id);
          item.appendChild(weight);
          list.appendChild(item);
        });
      }

      section.appendChild(list);
      tiersContainer.appendChild(section);
    });
  }

  function load(filter) {
    lastFilter = filter;
    var seq = ++requestSeq;
    clearError();
    setLoading(true);

    var url = API_URL;
    if (filter) {
      url += '?filter=' + encodeURIComponent(filter);
    }

    fetch(url, { headers: { Accept: 'application/json' } })
      .then(function (response) {
        if (!response.ok) {
          throw new Error('Request failed with status ' + response.status);
        }
        return response.json();
      })
      .then(function (data) {
        if (seq !== requestSeq) {
          return;
        }
        setLoading(false);
        renderTiers(data && data.tiers);
      })
      .catch(function (err) {
        if (seq !== requestSeq) {
          return;
        }
        setLoading(false);
        showError('Unable to load the weight inspector. ' + (err && err.message ? err.message : ''));
      });
  }

  form.addEventListener('submit', function (event) {
    event.preventDefault();
    load(filterInput.value.trim());
  });

  retryButton.addEventListener('click', function () {
    load(lastFilter);
  });

  load('');
})();
