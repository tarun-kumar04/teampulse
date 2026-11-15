<script lang="ts">
  import { onMount } from 'svelte';
  import { api } from '$lib/api';
  import { session } from '$lib/session.svelte';
  import type { TeamInsights } from '$lib/types';

  import PageHeader from '$lib/components/PageHeader.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';
  import StatusBadge from '$lib/components/StatusBadge.svelte';

  let teamId = $state('');
  let period = $state('CURRENT_MONTH');
  let data = $state<TeamInsights | null>(null);
  let busy = $state(false);
  let error = $state('');

  let selectedTeam = $derived(
    session.teams.find((team) => team.teamId === teamId)
  );

  async function load() {
    if (!teamId) {
      data = null;
      return;
    }

    busy = true;
    error = '';

    try {
      data = await api<TeamInsights>(
        'insight',
        `/v1/teams/${teamId}/insights?period=${period}`
      );
    } catch (e) {
      data = null;
      error = e instanceof Error
        ? e.message
        : 'Team insights are unavailable.';
    } finally {
      busy = false;
    }
  }

  function handleTeamChange(event: Event) {
    teamId = (event.currentTarget as HTMLSelectElement).value;
    void load();
  }

  function handlePeriodChange(event: Event) {
    period = (event.currentTarget as HTMLSelectElement).value;
    void load();
  }

  onMount(() => {
    if (session.teams[0]) {
      teamId = session.teams[0].teamId;
      void load();
    }
  });
</script>

<PageHeader
  eyebrow="TEAM VIEW · AGGREGATES ONLY"
  title="Team insights"
  description="Understand team-level patterns without exposing individual wellness records."
/>

<div class="filter-panel manager-filters">
  <label>
    Team
    <select value={teamId} onchange={handleTeamChange}>
      <option value="">Select a team</option>
      {#each session.teams as team}
        <option value={team.teamId}>{team.displayName}</option>
      {/each}
    </select>
  </label>

  <label>
    Reporting period
    <select value={period} onchange={handlePeriodChange}>
      <option value="CURRENT_MONTH">Current month</option>
      <option value="PREVIOUS_MONTH">Previous month</option>
    </select>
  </label>

  <button
    class="button secondary"
    onclick={load}
    disabled={!teamId || busy}
  >
    {busy ? 'Refreshing…' : 'Refresh'}
  </button>
</div>

{#if !session.teams.length}
  <section class="empty-card">
    <div class="empty-art">▤</div>
    <h2>No team is assigned</h2>
    <p>
      Team analytics appear after a team assignment is available
      in your account.
    </p>
  </section>

{:else if busy}
  <StatePanel
    kind="loading"
    title="Loading team aggregates"
    message="No employee-level records are requested."
  />

{:else if error}
  <StatePanel
    kind="error"
    title="Team data unavailable"
    message={error}
    action={load}
  />

{:else if data}

  {#if data.suppressed}
    <section class="suppression-card">
      <div class="suppression-icon">◈</div>

      <span class="eyebrow">PRIVACY PROTECTION ACTIVE</span>

      <h2>Not enough data to show a team metric</h2>

      <p>
        This reporting period does not meet the privacy threshold.
        Metrics and contributor counts are hidden.
      </p>

      <StatusBadge value="SUPPRESSED" />
    </section>

  {:else}
    <div class="notice privacy-notice">
      <span>◈</span>
      These are approved aggregates only. Individual records,
      names and rankings are never shown.
    </div>

    <div class="team-period">
      <div>
        <span class="eyebrow">
          {selectedTeam?.displayName ?? 'TEAM'}
        </span>
        <h2>Team snapshot</h2>
      </div>

      <div>
        <small>Reporting period</small>
        <strong>
          {new Date(data.periodStart).toLocaleDateString()}
          –
          {new Date(data.periodEnd).toLocaleDateString()}
        </strong>
      </div>
    </div>

    {#if Object.keys(data.metrics ?? {}).length}
      <div class="aggregate-grid">
        {#each Object.entries(data.metrics ?? {}) as [metric, value]}
          <tp-metric-card
            label={metric.replaceAll('_', ' ')}
            value={value}
            note="Approved team aggregate"
            tone="mint"
          ></tp-metric-card>
        {/each}
      </div>
    {:else}
      <div class="empty-card">
        <h2>No released metrics</h2>
        <p>
          There are no approved aggregates available for this period.
        </p>
      </div>
    {/if}
  {/if}

{:else}
  <div class="empty-card">
    <h2>Choose a team to begin</h2>
    <p>
      Only manager-authorized, privacy-protected aggregates
      are available here.
    </p>
  </div>
{/if}
