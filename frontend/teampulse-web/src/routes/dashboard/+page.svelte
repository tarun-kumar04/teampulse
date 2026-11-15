<script lang="ts">
  import { onMount } from 'svelte';
  import { api, ApiError, idempotencyKey } from '$lib/api';
  import { session } from '$lib/session.svelte';
  import {
    ACTIVITY_TYPES,
    type Badge,
    type Challenge,
    type EmployeeInsights,
    type Habit,
    type Participation
  } from '$lib/types';

  import PageHeader from '$lib/components/PageHeader.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';
  import Modal from '$lib/components/Modal.svelte';

  let busy = $state(true);
  let error = $state('');
  let habits = $state<Habit[]>([]);
  let challenges = $state<Challenge[]>([]);
  let participations = $state<Participation[]>([]);
  let insights = $state<EmployeeInsights | null>(null);
  let badges = $state<Badge[]>([]);

  let completionCount = $derived(
    insights?.activityTrend.reduce(
      (sum, item) => sum + item.completions,
      0
    ) ?? 0
  );

  // Transform API activity trend into the Stencil chart format.
  let trendData = $derived(
    (insights?.activityTrend ?? []).slice(-7).map((day) => ({
      label: new Date(`${day.date}T00:00:00`).toLocaleDateString(
        undefined,
        { weekday: 'short' }
      ),
      value: day.completions,
      date: day.date
    }))
  );

  let logOpen = $state(false);
  let logType = $state('');
  let logTime = $state(new Date().toISOString().slice(0, 16));
  let logBusy = $state(false);

  async function load() {
    busy = true;
    error = '';

    const results = await Promise.allSettled([
      api<Habit[]>('habit', '/v1/habits'),
      api<Challenge[]>('challenge', '/v1/challenges'),
      api<Participation[]>('challenge', '/v1/me/challenges'),
      api<EmployeeInsights>('insight', '/v1/me/insights'),
      api<Badge[]>('challenge', '/v1/me/badges')
    ]);

    const firstError = results.find(
      (result) => result.status === 'rejected'
    ) as PromiseRejectedResult | undefined;

    if (firstError) {
      error =
        firstError.reason instanceof ApiError &&
        firstError.reason.status === 401
          ? 'Your session needs to be renewed.'
          : firstError.reason instanceof Error
            ? firstError.reason.message
            : 'Some dashboard data could not be loaded.';
    }

    if (results[0].status === 'fulfilled') habits = results[0].value;
    if (results[1].status === 'fulfilled') challenges = results[1].value;
    if (results[2].status === 'fulfilled') participations = results[2].value;
    if (results[3].status === 'fulfilled') insights = results[3].value;
    if (results[4].status === 'fulfilled') badges = results[4].value;

    busy = false;
  }

  onMount(() => {
    void load();
  });

  let activeParticipations = $derived(
    participations.filter((item) => item.status === 'ACTIVE')
  );

  let nextChallenge = $derived(
    challenges.find((item) => new Date(item.endAt) >= new Date())
  );

  async function logActivity(event: SubmitEvent) {
    event.preventDefault();
    logBusy = true;
    error = '';

    try {
      await api('event', '/v1/activity-completions', {
        method: 'POST',
        headers: {
          'Idempotency-Key': idempotencyKey(),
          'X-Correlation-Id': crypto.randomUUID()
        },
        body: JSON.stringify({
          activityType: logType,
          completionTime: new Date(logTime).toISOString(),
          timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
        })
      });

      logOpen = false;
      error = '';
      await load();
    } catch (reason) {
      error =
        reason instanceof Error
          ? reason.message
          : 'Activity could not be recorded.';
    } finally {
      logBusy = false;
    }
  }
</script>

<PageHeader
  eyebrow="YOUR PERSONAL SPACE"
  title="A little progress adds up."
  description="Your wellbeing journey, all in one calm place."
>
  <button
    class="button secondary"
    onclick={() => {
      logType = ACTIVITY_TYPES[0];
      logOpen = true;
    }}
  >
    ＋ Log activity
  </button>

  <a class="button primary" href="/habits">
    Explore my habits <span>→</span>
  </a>
</PageHeader>

{#if busy}
  <StatePanel
    kind="loading"
    title="Gathering your progress"
    message="Your private dashboard is loading securely."
  />
{:else}
  {#if error}
    <div class="notice warning" role="status">
      {error}
      <button class="text-button" onclick={load}>Retry</button>
    </div>
  {/if}

  <div class="welcome-banner">
    <div>
      <span class="eyebrow">A FRESH START, EVERY DAY</span>
      <h2>Welcome back<span class="accent-dot">.</span></h2>
      <p>Consistency is built one small choice at a time.</p>
    </div>

    <div class="banner-art">
      <span class="sun">✳</span>
      <span class="leaf leaf-a">⌁</span>
      <span class="leaf leaf-b">⌁</span>
    </div>

    <div class="banner-caption">
      Make today count <span>↗</span>
    </div>
  </div>

  <div class="section-heading">
    <div>
      <span class="eyebrow">YOUR RHYTHM</span>
      <h2>Personal snapshot</h2>
    </div>

    <a class="text-link" href="/analytics">
      View my insights <span>→</span>
    </a>
  </div>

  <!-- Stencil metric cards -->
  <div class="metric-grid">
    <tp-metric-card
      label="Habits in your orbit"
      value={habits.length}
      note="Yours to shape"
      tone="mint"
    ></tp-metric-card>

    <tp-metric-card
      label="Active challenges"
      value={activeParticipations.length}
      note="Progress is personal"
      tone="peach"
    ></tp-metric-card>

    <tp-metric-card
      label="Completions · 30 days"
      value={completionCount}
      note="Your recent activity"
      tone="lavender"
    ></tp-metric-card>

    <tp-metric-card
      label="Badges earned"
      value={badges.length}
      note="Every milestone matters"
      tone="neutral"
    ></tp-metric-card>
  </div>

  <div class="dashboard-grid">
    <!-- Stencil activity trend chart -->
    <section class="surface-card">
      <div class="card-heading">
        <div>
          <span class="eyebrow">THIS WEEK</span>
        </div>

        <a class="text-link" href="/analytics">Details →</a>
      </div>

      <tp-trend-chart
        data={trendData}
        heading="My activity"
        valueLabel="Completions"
        emptyMessage="Your activity trend will appear here as you go."
        height={160}
      ></tp-trend-chart>
    </section>

    <!-- Existing challenge section -->
    <section class="surface-card">
      <div class="card-heading">
        <div>
          <span class="eyebrow">A GOOD PLACE TO BEGIN</span>
          <h2>On your horizon</h2>
        </div>

        <a class="text-link" href="/challenges">
          All challenges →
        </a>
      </div>

      {#if nextChallenge}
        <div class="challenge-highlight">
          <div class="challenge-symbol">◇</div>

          <div>
            <h3>{nextChallenge.name}</h3>
            <p>{nextChallenge.eligibleActivityTypes.join(' · ')}</p>
            <small>
              Ends {new Date(nextChallenge.endAt).toLocaleDateString()}
            </small>
          </div>
        </div>
      {:else}
        <div class="quiet-empty">
          <span>◇</span>
          <p>New challenges will show up here.</p>
        </div>
      {/if}

      <div class="privacy-inline">
        <span>◈</span>
        Your personal data is visible only to you.
      </div>
    </section>
  </div>
{/if}

<!-- Existing activity logging modal -->
<Modal bind:open={logOpen} title="Log a personal activity">
  <form class="form-stack" onsubmit={logActivity}>
    <label>
      Activity type

      <select bind:value={logType} required>
        {#each ACTIVITY_TYPES as type}
          <option value={type}>{type.replaceAll('_', ' ')}</option>
        {/each}
      </select>
    </label>

    <label>
      When
      <input type="datetime-local" bind:value={logTime} required />
    </label>

    <p class="form-hint">
      This records a self-reported activity for your own history.
      Challenge scoring and streak updates may be processed asynchronously.
    </p>

    <div class="form-actions">
      <button
        class="button secondary"
        type="button"
        onclick={() => (logOpen = false)}
      >
        Cancel
      </button>

      <button
        class="button primary"
        disabled={logBusy || !logType}
      >
        {logBusy ? 'Recording…' : 'Record activity'}
      </button>
    </div>
  </form>
</Modal>
