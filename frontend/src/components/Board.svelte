<script>
  /** @typedef {{ id: string, label: string, effectiveWeight: number }} Entity */
  /** @typedef {{ tier: string, ceiling: number, entities: Entity[] }} TierGroup */

  /** @type {TierGroup[]} */
  export let tiers = [];

  const TIER_RANK = {
    T3: 3,
    T2: 2,
    T1: 1
  };

  const TIER_ROLE_LABEL = {
    T3: 'Rank 1 · Highest priority',
    T2: 'Rank 2 · Transitional layer',
    T1: 'Rank 3 · Baseline floor'
  };

  /**
   * Sort tiers so T3 always outranks T2 and T2 outranks T1.
   * @param {TierGroup[]} list
   * @returns {TierGroup[]}
   */
  function sortTiersByPrecedence(list) {
    return [...list].sort((a, b) => {
      const rankA = TIER_RANK[a.tier] ?? 0;
      const rankB = TIER_RANK[b.tier] ?? 0;
      if (rankA !== rankB) {
        return rankB - rankA;
      }
      return Number(b.ceiling ?? 0) - Number(a.ceiling ?? 0);
    });
  }

  /**
   * Format a numeric weight safely.
   * @param {number} value
   * @param {number} decimals
   */
  function formatNumber(value, decimals) {
    const numeric = Number(value);
    return Number.isFinite(numeric) ? numeric.toFixed(decimals) : '0.00';
  }

  /**
   * Compute percentage width for visual precedence comparison.
   * @param {number} value
   * @param {number} max
   */
  function toPercent(value, max) {
    const numeric = Number(value);
    if (!Number.isFinite(numeric) || max <= 0) {
      return 0;
    }
    return Math.max(0, Math.min(100, (numeric / max) * 100));
  }

  $: orderedTiers = sortTiersByPrecedence(tiers);
  $: maxCeiling = Math.max(...orderedTiers.map((t) => Number(t.ceiling) || 0), 8.0);
</script>

<div class="tier-list" aria-label="Tier weight hierarchy">
  {#each orderedTiers as tier (tier.tier)}
    <section class="tier-group" aria-labelledby={`tier-${tier.tier}-heading`}>
      <div class="tier-header">
        <h2 id={`tier-${tier.tier}-heading`}>
          <span class="tier-code">{tier.tier}</span>
          <span class="ceiling">ceiling {formatNumber(tier.ceiling, 1)}</span>
        </h2>
        {#if TIER_ROLE_LABEL[tier.tier]}
          <span class="tier-rank">{TIER_ROLE_LABEL[tier.tier]}</span>
        {/if}
      </div>

      <div class="ceiling-bar" aria-hidden="true">
        <div
          class="ceiling-bar-fill"
          style={`width: ${toPercent(tier.ceiling, maxCeiling)}%`}
        ></div>
      </div>

      {#if !tier.entities || tier.entities.length === 0}
        <p class="empty-tier">No entities in {tier.tier}.</p>
      {:else}
        <table>
          <caption class="visually-hidden">
            Entities in tier {tier.tier} with their computed effective weights
          </caption>
          <thead>
            <tr>
              <th scope="col">Entity</th>
              <th scope="col">Effective weight</th>
            </tr>
          </thead>
          <tbody>
            {#each tier.entities as entity (entity.id)}
              <tr>
                <th scope="row">{entity.label ?? entity.id}</th>
                <td>
                  <span class="weight-value">{formatNumber(entity.effectiveWeight, 2)}</span>
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      {/if}
    </section>
  {/each}
</div>

<style>
  .tier-list {
    display: flex;
    flex-direction: column;
    gap: var(--space-4);
    width: 100%;
    box-sizing: border-box;
  }

  .tier-group {
    background: var(--color-surface-muted);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
    padding: var(--space-3);
    box-sizing: border-box;
    min-width: 0;
  }

  .tier-header {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    justify-content: space-between;
    gap: var(--space-2);
    margin-bottom: var(--space-2);
  }

  .tier-group h2 {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: var(--space-2);
    margin: 0;
    font-size: var(--font-size-lg);
  }

  .ceiling,
  .tier-rank {
    font-size: var(--font-size-sm);
    font-weight: 400;
    color: var(--color-text-muted);
  }

  .ceiling-bar {
    width: 100%;
    height: 0.375rem;
    background: var(--color-border);
    border-radius: var(--radius-sm);
    overflow: hidden;
    margin-bottom: var(--space-3);
  }

  .ceiling-bar-fill {
    height: 100%;
    background: var(--color-accent);
  }

  .empty-tier {
    margin: 0;
    color: var(--color-text-muted);
    font-size: var(--font-size-sm);
  }

  table {
    width: 100%;
    border-collapse: collapse;
    background: var(--color-surface);
    table-layout: fixed;
  }

  th,
  td {
    text-align: left;
    padding: var(--space-2);
    border-bottom: 1px solid var(--color-border);
    font-size: var(--font-size-base);
    overflow-wrap: anywhere;
  }

  tbody tr:last-child th,
  tbody tr:last-child td {
    border-bottom: none;
  }

  .weight-value {
    font-variant-numeric: tabular-nums;
  }

  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }

  @media (max-width: 48rem) {
    .tier-group {
      padding: var(--space-2);
    }

    table,
    thead,
    tbody,
    tr,
    th,
    td {
      display: block;
      width: 100%;
      box-sizing: border-box;
    }

    thead {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
    }

    tbody tr {
      border-bottom: 1px solid var(--color-border);
      padding: var(--space-2);
    }

    tbody tr:last-child {
      border-bottom: none;
    }

    th,
    td {
      border-bottom: none;
      padding: var(--space-1) 0;
      overflow-wrap: anywhere;
    }

    td::before {
      content: 'Effective weight: ';
      color: var(--color-text-muted);
      font-size: var(--font-size-sm);
    }
  }
</style>
