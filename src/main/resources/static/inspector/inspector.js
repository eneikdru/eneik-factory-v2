(function () {
  "use strict";

  var TIER_ORDER = ["T3", "T2", "T1"];
  var TIER_CEILINGS = { T3: 8.0, T2: 4.0, T1: 1.5 };
  var TIER_BASE = { T3: 5.0, T2: 2.5, T1: 1.0 };

  var state = {
    filter: "all",
    lastRequestedFilter: "all",
    loading: false
  };

  var els = {
    form: document.getElementById("filter-form"),
    filter: document.getElementById("tier-filter"),
    status: document.getElementById("status"),
    error: document.getElementById("error"),
    errorMessage: document.getElementById("error-message"),
    retry: document.getElementById("retry"),
    progress: document.getElementById("progress"),
    tiers: document.getElementById("tiers")
  };

  function computeEffectiveWeight(entity) {
    var base = typeof entity.baseWeight === "number" ? entity.baseWeight : TIER_BASE[entity.tier];
    var ceiling = TIER_CEILINGS[entity.tier];
    var raw = base;
    if (typeof entity.modifier === "number") {
      raw = base * entity.modifier;
    }
    if (typeof ceiling === "number" && raw > ceiling) {
      raw = ceiling;
    }
    return Math.round(raw * 100) / 100;
  }

  function setLoading(isLoading) {
    state.loading = isLoading;
    els.progress.hidden = !isLoading;
    els.progress.setAttribute("aria-hidden", isLoading ? "false" : "true");
    els.status.textContent = isLoading ? "Loading weights\u2026" : "";
  }

  function showError(message) {
    els.error.hidden = false;
    els.errorMessage.textContent = message;
  }

  function clearError() {
    els.error.hidden = true;
    els.errorMessage.textContent = "";
  }

  function renderTiers(entities) {
    els.tiers.textContent = "";
    var visible = entities.filter(function (e) {
      return state.filter === "all" || e.tier === state.filter;
    });

    TIER_ORDER.forEach(function (tier) {
      var inTier = visible.filter(function (e) { return e.tier === tier; });
      if (inTier.length === 0) { return; }

      var section = document.createElement("section");
      section.className = "tier";
      section.setAttribute("aria-label", "Tier " + tier);

      var header = document.createElement("div");
      header.className = "tier-header";

      var name = document.createElement("h2");
      name.className = "tier-name";
      name.textContent = tier;

      var ceiling = document.createElement("p");
      ceiling.className = "tier-ceiling";
      ceiling.textContent = "Ceiling: " + TIER_CEILINGS[tier].toFixed(1);

      header.appendChild(name);
      header.appendChild(ceiling);
      section.appendChild(header);

      var list = document.createElement("ul");
      list.className = "entity-list";

      inTier.forEach(function (entity) {
        var li = document.createElement("li");
        li.className = "entity";

        var id = document.createElement("span");
        id.className = "entity-id";
        id.textContent = entity.id;

        var weight = document.createElement("span");
        weight.className = "entity-weight";
        weight.textContent = "Effective weight: " + computeEffectiveWeight(entity).toFixed(2);

        li.appendChild(id);
        li.appendChild(weight);
        list.appendChild(li);
      });

      section.appendChild(list);
      els.tiers.appendChild(section);
    });
  }

  function fetchWeights(filter) {
    state.lastRequestedFilter = filter;
    setLoading(true);
    clearError();

    var url = "/api/weights";
    if (filter && filter !== "all") {
      url += "?tier=" + encodeURIComponent(filter);
    }

    return fetch(url, { headers: { Accept: "application/json" } })
      .then(function (response) {
        if (!response.ok) {
          throw new Error("Request failed with status " + response.status);
        }
        return response.json();
      })
      .then(function (data) {
        var entities = Array.isArray(data) ? data : (data && data.entities) || [];
        renderTiers(entities);
        setLoading(false);
      })
      .catch(function (err) {
        setLoading(false);
        showError("Could not load weights: " + err.message);
      });
  }

  els.form.addEventListener("submit", function (event) {
    event.preventDefault();
    state.filter = els.filter.value;
    fetchWeights(state.filter);
  });

  els.retry.addEventListener("click", function () {
    els.filter.value = state.lastRequestedFilter;
    state.filter = state.lastRequestedFilter;
    fetchWeights(state.lastRequestedFilter);
  });

  fetchWeights(state.filter);
})();
