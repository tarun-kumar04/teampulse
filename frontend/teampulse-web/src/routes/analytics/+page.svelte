<script lang="ts">
  import { onMount } from 'svelte';
  import { api } from '$lib/api';
  import { ACTIVITY_TYPES, type EmployeeInsights } from '$lib/types';

  import PageHeader from '$lib/components/PageHeader.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';

  let data = $state<EmployeeInsights | null>(null);
  let busy = $state(true);
  let error = $state('');

  let activityType = $state('');
  let from = $state(
    new Date(Date.now() - 29 * 86400000).toISOString().slice(0, 10)
  );
  let to = $state(new Date().toISOString().slice(0, 10));

  const activityOptions = ACTIVITY_TYPES.map((value) => ({
    value,
    label: value.replaceAll('_', ' ')
  }));

  async function load() {
    busy = true;
    error = '';

    try {
      const now = new Date();
      const selectedEnd = new Date(`${to}T23:59:59.999Z`);
      const end = selectedEnd > now ? now : selectedEnd;

      const query =
        `/v1/me/insights?from=${encodeURIComponent(
          new Date(`${from}T00:00:00Z`).toISOString()
        )}` +
        `&to=${encodeURIComponent(end.toISOString())}` +
        (activityType
          ? `&activityType=${encodeURIComponent(activityType)}`
          : '');

      data = await api<EmployeeInsights>('insight', query);
    } catch (e) {
      error =
        e instanceof Error
          ? e.message
          : 'Your insights could not be loaded.';
    } finally {
      busy = false;
    }
  }

  function handleActivityTypeChange(event: CustomEvent<string>) {
    activityType = event.detail;
  }

  function handleDateRangeChange(
    event: CustomEvent<{ from: string; to: string }>
  ) {
    from = event.detail.from;
    to = event.detail.to;
  }

  onMount(() => {
    void load();
  });

  let total = $derived(
    data?.activityTrend.reduce(
      (sum, day) => sum + day.completions,
      0
    ) ?? 0
  );

  let trendData = $derived(
    (data?.activityTrend ?? []).map((day) => ({
      label: new Date(`${day.date}T00:00:00`).toLocaleDateString(
        undefined,
        { month: 'short', day: 'numeric' }
      ),
      value: day.completions,
      date: day.date
    }))
  );
</script>

<PageHeader
  eyebrow="ONLY VISIBLE TO YOU"
  title="My insights"
  description="Reflect on your own activity, streaks and milestones. No one else can see this page."
/>

<div class="filter-panel">
  <tp-date-range-filter
    from={from}
    to={to}
    fromLabel="From"
    toLabel="To"
    ondateRangeChange={handleDateRangeChange}
  ></tp-date-range-filter>

  <tp-activity-type-filter
    label="Activity type"
    allLabel="All activity types"
    options={activityOptions}
    value={activityType}
    onactivityTypeChange={handleActivityTypeChange}
  ></tp-activity-type-filter>

  <button class="button secondary" onclick={load}>
    Apply filters
  </button>
</div>

{#if error}
  <div class="notice warning" role="alert">
    {error}
    <button class="text-button" onclick={load}>Retry</button>
  </div>
{/if}

{#if busy}
  <StatePanel
    kind="loading"
    title="Gathering your insights"
    message="Only your own records are included."
  />
{:else if data}

  <section class="surface-card personal-progress">
    <div class="card-heading">
      <div>
        <span class="eyebrow">YOUR PARTICIPATION</span>
        <h2>Challenge progress</h2>
      </div>
    </div>

    {#if data.challenges.length}
      <ul class="badge-list">
        {#each data.challenges as challenge}
          <li>
            <span class="badge-emblem">◇</span>
            <div>
              <strong>
                Challenge {challenge.challengeId.slice(0, 8)}
              </strong>
              <small>
                {challenge.progressValue} {challenge.progressUnit}
                · updated {new Date(challenge.updatedAt).toLocaleDateString()}
              </small>
            </div>
          </li>
        {/each}
      </ul>
    {:else}
      <div class="quiet-empty">
        <span>◇</span>
        <p>
          Your challenge progress will appear here after participation
          data is available.
        </p>
      </div>
    {/if}
  </section>

  <div class="metric-grid insight-metrics">
    <tp-metric-card
      label="Completions in range"
      value={total}
      note="Based on the selected period"
      tone="mint"
    ></tp-metric-card>

    <tp-metric-card
      label="Current streak"
      value={data.streaks[0]?.currentCount ?? 0}
      note="Your personal streak"
      tone="peach"
    ></tp-metric-card>

    <tp-metric-card
      label="Best streak"
      value={data.streaks[0]?.bestCount ?? 0}
      note="A milestone to celebrate"
      tone="lavender"
    ></tp-metric-card>

    <tp-metric-card
      label="Badges"
      value={data.badges.length}
      note="Earned by you"
      tone="neutral"
    ></tp-metric-card>
  </div>

  <div class="analytics-grid">
    <section class="surface-card">
      <div class="card-heading">
        <div>
          <span class="eyebrow">YOUR TREND</span>
          <h2>Daily completions</h2>
        </div>
      </div>

      <tp-trend-chart
        data={trendData}
        heading="Daily activity"
        valueLabel="Completions"
        emptyMessage="No activity in this date range yet."
        height={220}
      ></tp-trend-chart>
    </section>

    <section class="surface-card">
      <div class="card-heading">
        <div>
          <span class="eyebrow">MILESTONES</span>
          <h2>My badges</h2>
        </div>
      </div>

      {#if data.badges.length}
        <ul class="badge-list">
          {#each data.badges as badge}
            <li>
              <span class="badge-emblem">✳</span>
              <div>
                <strong>{badge.badgeCode.replaceAll('_', ' ')}</strong>
                <small>
                  Earned {new Date(badge.awardedAt).toLocaleDateString()}
                </small>
              </div>
            </li>
          {/each}
        </ul>
      {:else}
        <div class="quiet-empty">
          <span>✳</span>
          <p>Your badges will show up here.</p>
        </div>
      {/if}
    </section>
  </div>

  <section class="surface-card activity-table">
    <div class="card-heading">
      <div>
        <span class="eyebrow">RECENT ACTIVITY</span>
        <h2>Your activity history</h2>
      </div>
    </div>

    {#if data.activities.items.length}
      <div class="table-scroll">
        <table>
          <thead>
            <tr>
              <th>Activity</th>
              <th>When</th>
            </tr>
          </thead>
          <tbody>
            {#each data.activities.items as item}
              <tr>
                <td>{item.activityType.replaceAll('_', ' ')}</td>
                <td>{new Date(item.completedAt).toLocaleString()}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="quiet-empty">
        <p>No activity has been recorded in this period.</p>
      </div>
    {/if}
  </section>
{/if}
