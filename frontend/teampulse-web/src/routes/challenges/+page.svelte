<script lang="ts">
  import { onMount } from 'svelte';
  import { api, idempotencyKey } from '$lib/api';
  import { session } from '$lib/session.svelte';
  import {
    ACTIVITY_TYPES,
    type Challenge,
    type Participation,
    type Badge
  } from '$lib/types';

  import PageHeader from '$lib/components/PageHeader.svelte';
  import Modal from '$lib/components/Modal.svelte';
  import StatusBadge from '$lib/components/StatusBadge.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';

  interface TeamProgress {
    suppressed: boolean;
    averageProgress: number | null;
    progressUnit: string;
  }

  let challenges = $state<Challenge[]>([]);
  let joined = $state<Participation[]>([]);
  let badges = $state<Badge[]>([]);
  let busy = $state(true);
  let error = $state('');
  let notice = $state('');
  let filter = $state('ALL');

  let createOpen = $state(false);
  let selected = $state<Challenge | null>(null);

  let teamId = $state('');
  let name = $state('');
  let types = $state('WALKING');
  let startAt = $state(new Date().toISOString().slice(0, 16));
  let endAt = $state('');
  let points = $state(1);
  let badgeRulesInput = $state('');
  let saving = $state(false);

  let teamProgress = $state<Record<string, TeamProgress>>({});

  let canCreate = $derived(
    session.me?.roles.includes('MANAGER') ?? false
  );

  let isManager = $derived(
    session.me?.roles.includes('MANAGER') ?? false
  );

  let active = $derived(
    joined.filter((item) => item.status === 'ACTIVE')
  );

  let filtered = $derived.by(() => {
    const now = new Date();

    if (filter === 'ALL') return challenges;

    if (filter === 'ACTIVE') {
      return challenges.filter((challenge) => {
        const starts = new Date(challenge.startAt);
        const ends = new Date(challenge.endAt);

        return starts <= now && ends >= now;
      });
    }

    if (filter === 'ENDED') {
      return challenges.filter(
        (challenge) => new Date(challenge.endAt) < now
      );
    }

    return challenges;
  });

  function handleStatusChange(event: CustomEvent<string>) {
    filter = event.detail;
  }

  async function load() {
    busy = true;
    error = '';

    const results = await Promise.allSettled([
      api<Challenge[]>('challenge', '/v1/challenges'),
      api<Participation[]>('challenge', '/v1/me/challenges'),
      api<Badge[]>('challenge', '/v1/me/badges')
    ]);

    if (results[0].status === 'fulfilled') {
      challenges = results[0].value;
    } else {
      error = 'Challenges are temporarily unavailable.';
    }

    if (results[1].status === 'fulfilled') {
      joined = results[1].value;
    }

    if (results[2].status === 'fulfilled') {
      badges = results[2].value;
    }

    busy = false;
  }

  onMount(() => {
    void load();
  });

  function participation(id: string) {
    return joined.find(
      (item) => item.challengeId === id && item.status === 'ACTIVE'
    );
  }

  function nextBadgeThreshold(challenge: Challenge) {
    if (!challenge.badgeRules?.length) return null;

    return Math.min(
      ...challenge.badgeRules.map((rule) => rule.minimumProgress)
    );
  }

  async function join(challenge: Challenge) {
    selected = challenge;

    try {
      await api<Participation>(
        'challenge',
        `/v1/challenges/${challenge.challengeId}/participations`,
        {
          method: 'POST',
          headers: { 'Idempotency-Key': idempotencyKey() },
          body: JSON.stringify({ leaderboardOptIn: false })
        }
      );

      notice = 'You joined. Progress may take a little time to update.';
      await load();
    } catch (e) {
      error = e instanceof Error
        ? e.message
        : 'Could not join this challenge.';
    } finally {
      selected = null;
    }
  }

  async function leave(challenge: Challenge) {
    try {
      await api<Participation>(
        'challenge',
        `/v1/challenges/${challenge.challengeId}/participations/me`,
        {
          method: 'DELETE',
          headers: { 'Idempotency-Key': idempotencyKey() }
        }
      );

      notice = 'You left the challenge.';
      await load();
    } catch (e) {
      error = e instanceof Error
        ? e.message
        : 'Could not update your participation.';
    }
  }

  async function showTeam(challenge: Challenge) {
    try {
      const result = await api<TeamProgress>(
        'challenge',
        `/v1/challenges/${challenge.challengeId}/team-progress`
      );

      teamProgress = {
        ...teamProgress,
        [challenge.challengeId]: result
      };
    } catch (e) {
      error = e instanceof Error
        ? e.message
        : 'Team progress is unavailable.';
    }
  }

  async function createChallenge(event: SubmitEvent) {
    event.preventDefault();

    if (!teamId) return;

    const eligibleActivityTypes = types
      .split(',')
      .map((x) => x.trim().toUpperCase().replaceAll(' ', '_'))
      .filter(Boolean);

    if (!eligibleActivityTypes.length) {
      error = 'Choose at least one eligible activity type.';
      return;
    }

    if (
      eligibleActivityTypes.some(
        (type) => !ACTIVITY_TYPES.includes(
          type as typeof ACTIVITY_TYPES[number]
        )
      )
    ) {
      error = `Choose only supported activity types: ${ACTIVITY_TYPES.join(', ')}.`;
      return;
    }

    const badgeRules = badgeRulesInput.trim()
      ? badgeRulesInput.split(',').map((value) => {
          const [badgeCode, threshold] = value.trim().split(':');

          return {
            badgeCode: badgeCode?.trim(),
            minimumProgress: Number(threshold)
          };
        })
      : [];

    if (
      badgeRules.some(
        (rule) =>
          !rule.badgeCode ||
          !/^[A-Z][A-Z0-9_]{1,63}$/.test(rule.badgeCode) ||
          !Number.isInteger(rule.minimumProgress) ||
          rule.minimumProgress < 1
      )
    ) {
      error =
        'Badge rules must use CODE:positive-integer format, for example FIRST_STEP:10.';
      return;
    }

    if (!endAt || new Date(endAt) <= new Date(startAt)) {
      error = 'End date must be after the start date.';
      return;
    }

    saving = true;
    error = '';

    try {
      await api<Challenge>('challenge', '/v1/challenges', {
        method: 'POST',
        headers: { 'Idempotency-Key': idempotencyKey() },
        body: JSON.stringify({
          teamId,
          name,
          startAt: new Date(startAt).toISOString(),
          endAt: new Date(endAt).toISOString(),
          eligibleActivityTypes,
          scoringRule: {
            pointsPerActivity: Number(points)
          },
          badgeRules
        })
      });

      createOpen = false;
      notice = 'Challenge created.';
      badgeRulesInput = '';

      await load();
    } catch (e) {
      error = e instanceof Error
        ? e.message
        : 'Could not create challenge.';
    } finally {
      saving = false;
    }
  }
</script>

<PageHeader
  eyebrow="GROW AT YOUR OWN PACE"
  title="Challenges"
  description="Find a shared goal. Your participation and personal progress stay yours."
>
  {#if canCreate}
    <button class="button primary" onclick={() => createOpen = true}>
      ＋ Create challenge
    </button>
  {/if}
</PageHeader>

{#if notice}
  <div class="notice success" role="status">
    {notice}
    <button
      class="dismiss"
      onclick={() => notice = ''}
      aria-label="Dismiss"
    >×</button>
  </div>
{/if}

{#if error}
  <div class="notice warning" role="alert">
    {error}
    <button class="text-button" onclick={load}>Retry</button>
  </div>
{/if}

<div class="challenge-summary">
  <div>
    <span class="eyebrow">YOUR PARTICIPATION</span>
    <strong>{active.length}</strong>
    <small>active challenge{active.length === 1 ? '' : 's'}</small>
  </div>

  <div>
    <span class="eyebrow">MILESTONES</span>
    <strong>{badges.length}</strong>
    <small>badges earned</small>
  </div>

  <div class="summary-note">
    Challenge scores belong to each participant. Managers only see
    privacy-safe team aggregates.
  </div>
</div>

<div class="filter-row">
  <span class="eyebrow">DISCOVER</span>

  <tp-challenge-status-filter
    onchallengeStatusChange={handleStatusChange}
  ></tp-challenge-status-filter>
</div>

{#if busy}
  <StatePanel
    kind="loading"
    title="Finding your challenges"
    message="Challenge details are loading securely."
  />
{:else if !filtered.length}
  <section class="empty-card">
    <div class="empty-art">◇</div>
    <h2>No challenges here yet</h2>
    <p>When your team launches a challenge, it will appear here.</p>
  </section>
{:else}
  <div class="challenge-list">
    {#each filtered as challenge}
      {@const joinedParticipation = participation(challenge.challengeId)}
      {@const badgeThreshold = nextBadgeThreshold(challenge)}

      <article class="challenge-card">
        <div class="challenge-card-head">
          <div class="challenge-symbol">◇</div>

          <div class="challenge-main">
            <div class="chip-row">
              <span class="badge neutral">TEAM CHALLENGE</span>

              {#if new Date(challenge.endAt) < new Date()}
                <StatusBadge value="ENDED" />
              {:else}
                <StatusBadge
                  value={joinedParticipation ? 'JOINED' : 'OPEN'}
                />
              {/if}
            </div>

            <h2>{challenge.name}</h2>

            <p>
              {challenge.eligibleActivityTypes
                .map((type) => type.replaceAll('_', ' '))
                .join(' · ')}
            </p>
          </div>

          <div class="challenge-points">
            <strong>{challenge.pointsPerActivity}</strong>
            <small>points / activity</small>
          </div>
        </div>

        <div class="challenge-card-foot">
          <div>
            <span>
              Starts {new Date(challenge.startAt).toLocaleDateString()}
            </span>
            <span>
              Ends {new Date(challenge.endAt).toLocaleDateString()}
            </span>
          </div>

          <div class="challenge-actions">
            {#if isManager}
              <button
                class="button secondary small"
                onclick={() => showTeam(challenge)}
              >
                Team progress
              </button>
            {:else}
              <a class="text-link" href="/analytics">My progress →</a>
            {/if}

            {#if joinedParticipation}
              <button
                class="button secondary small"
                onclick={() => leave(challenge)}
              >
                Leave
              </button>
            {:else if new Date(challenge.endAt) >= new Date()}
              <button
                class="button primary small"
                onclick={() => join(challenge)}
                disabled={selected?.challengeId === challenge.challengeId}
              >
                {selected?.challengeId === challenge.challengeId
                  ? 'Joining…'
                  : 'Join challenge'}
              </button>
            {/if}
          </div>
        </div>

        {#if joinedParticipation && badgeThreshold !== null}
          <div class="personal-progress-inline">
            <tp-progress-card
              heading="Your progress"
              description="Progress toward the first badge milestone"
              value={joinedParticipation.progressValue}
              max={badgeThreshold}
              unit={joinedParticipation.progressUnit}
            ></tp-progress-card>
          </div>
        {/if}

        {#if isManager && teamProgress[challenge.challengeId]}
          <div class="team-progress-inline">
            {#if teamProgress[challenge.challengeId].suppressed}
              <span>
                Team progress is suppressed because the group is too small
                to protect privacy.
              </span>
            {:else}
              <span>
                Team average:
                {teamProgress[challenge.challengeId].averageProgress ?? '—'}
                {teamProgress[challenge.challengeId].progressUnit}
              </span>
            {/if}
          </div>
        {/if}
      </article>
    {/each}
  </div>
{/if}

<Modal bind:open={createOpen} title="Create a team challenge">
  <form class="form-stack" onsubmit={createChallenge}>
    <label>
      Team
      <select bind:value={teamId} required>
        <option value="" disabled>Select a team</option>
        {#each session.teams as team}
          <option value={team.teamId}>{team.displayName}</option>
        {/each}
      </select>
    </label>

    <label>
      Challenge name
      <input bind:value={name} maxlength="120" required />
    </label>

    <label>
      Eligible activity types
      <input
        bind:value={types}
        required
        placeholder="WALKING, MEDITATION"
      />
      <small>Use uppercase activity codes separated by commas.</small>
    </label>

    <div class="form-grid">
      <label>
        Starts
        <input type="datetime-local" bind:value={startAt} required />
      </label>

      <label>
        Ends
        <input type="datetime-local" bind:value={endAt} required />
      </label>
    </div>

    <label>
      Points per activity
      <input
        type="number"
        min="1"
        max="1000"
        bind:value={points}
        required
      />
    </label>

    <label>
      Badge rules
      <input
        bind:value={badgeRulesInput}
        placeholder="FIRST_STEP:10, CONSISTENT:50"
      />
      <small>Optional comma-separated CODE:threshold values.</small>
    </label>

    <p class="form-hint">
      The service checks team-management permission. Creating a challenge
      does not grant access to participant wellness records.
    </p>

    <div class="form-actions">
      <button
        class="button secondary"
        type="button"
        onclick={() => createOpen = false}
      >
        Cancel
      </button>

      <button class="button primary" disabled={saving}>
        {saving ? 'Creating…' : 'Create challenge'}
      </button>
    </div>
  </form>
</Modal>
