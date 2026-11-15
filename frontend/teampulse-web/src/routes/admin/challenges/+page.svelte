<script lang="ts">
  import { onMount } from 'svelte';
  import { api, idempotencyKey } from '$lib/api';
  import type { Challenge } from '$lib/types';
  import PageHeader from '$lib/components/PageHeader.svelte';
  import Modal from '$lib/components/Modal.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';
  import StatusBadge from '$lib/components/StatusBadge.svelte';

  interface AdminTeam { teamId: string; displayName: string; createdAt: string }
  let challenges = $state<Challenge[]>([]);
  let adminTeams = $state<AdminTeam[]>([]);
  let busy = $state(true);
  let saving = $state(false);
  let error = $state('');
  let notice = $state('');
  let selected = $state<Challenge | null>(null);
  let editOpen = $state(false);
  let createOpen = $state(false);
  let createTeamId = $state('');
  let createName = $state('');
  let createStart = $state(new Date().toISOString().slice(0, 16));
  let createEnd = $state('');
  let createTypes = $state('WALKING');
  let createPoints = $state(1);
  let createBadgeRules = $state('');
  let name = $state('');
  let startAt = $state('');
  let endAt = $state('');
  let activityTypes = $state('');
  let points = $state(1);
  let badgeRules = $state('');
  let editConfiguration = $state(false);

  async function load() {
    busy = true;
    error = '';
    try { challenges = await api<Challenge[]>('challenge', '/v1/challenges'); }
    catch (e) { error = e instanceof Error ? e.message : 'Challenges could not be loaded.'; }
    try { adminTeams = await api<AdminTeam[]>('identity', '/v1/admin/teams'); }
    catch (e) { error = e instanceof Error ? e.message : 'Teams could not be loaded.'; }
    finally { busy = false; }
  }

  onMount(() => { void load(); });

  function edit(challenge: Challenge) {
    selected = challenge;
    editConfiguration = false;
    name = challenge.name;
    startAt = challenge.startAt.slice(0, 16);
    endAt = challenge.endAt.slice(0, 16);
    activityTypes = challenge.eligibleActivityTypes.join(', ');
    points = challenge.pointsPerActivity;
    badgeRules = challenge.badgeRules.map(rule => `${rule.badgeCode}:${rule.minimumProgress}`).join(', ');
    editOpen = true;
  }

  async function save(event: SubmitEvent) {
    event.preventDefault();
    if (!selected) return;
    saving = true; error = ''; notice = '';
    const fullConfig = editConfiguration && new Date(selected.startAt) > new Date();
    const body: Record<string, unknown> = { name };
    if (fullConfig) {
      const types = activityTypes.split(',').map(value => value.trim().toUpperCase().replaceAll(' ', '_')).filter(Boolean);
      const rules = badgeRules.trim() ? badgeRules.split(',').map(value => {
        const [badgeCode, threshold] = value.trim().split(':');
        return { badgeCode: badgeCode?.trim(), minimumProgress: Number(threshold) };
      }) : [];
      if (!types.length || types.some(value => !/^[A-Z][A-Z0-9_]{1,63}$/.test(value))) {
        error = 'Enter valid activity codes separated by commas.'; saving = false; return;
      }
      if (rules.some(rule => !rule.badgeCode || !Number.isInteger(rule.minimumProgress) || rule.minimumProgress < 1)) {
        error = 'Badge rules must use CODE:positive-integer format.'; saving = false; return;
      }
      Object.assign(body, { startAt: new Date(startAt).toISOString(), endAt: new Date(endAt).toISOString(), eligibleActivityTypes: types, pointsPerActivity: Number(points), badgeRules: rules });
    }
    try {
      await api<Challenge>('challenge', `/v1/challenges/${selected.challengeId}`, { method: 'PATCH', body: JSON.stringify(body) });
      notice = fullConfig ? 'Challenge configuration updated.' : 'Challenge name updated.';
      editOpen = false;
      await load();
    } catch (e) { error = e instanceof Error ? e.message : 'Challenge could not be updated.'; }
    finally { saving = false; }
  }


  async function createChallenge(event: SubmitEvent) {
    event.preventDefault();
    const eligibleActivityTypes = createTypes.split(',').map(value => value.trim().toUpperCase().replaceAll(' ', '_')).filter(Boolean);
    const badgeRules = createBadgeRules.trim() ? createBadgeRules.split(',').map(value => {
      const [badgeCode, threshold] = value.trim().split(':');
      return { badgeCode: badgeCode?.trim(), minimumProgress: Number(threshold) };
    }) : [];
    if (!createTeamId || !eligibleActivityTypes.length) { error = 'Choose a team and at least one activity type.'; return; }
    if (badgeRules.some(rule => !rule.badgeCode || !/^[A-Z][A-Z0-9_]{1,63}$/.test(rule.badgeCode) || !Number.isInteger(rule.minimumProgress) || rule.minimumProgress < 1)) {
      error = 'Badge rules must use CODE:positive-integer format, for example FIRST_STEP:10.'; return;
    }
    if (!createEnd || new Date(createEnd) <= new Date(createStart)) { error = 'End date must be after the start date.'; return; }
    saving = true; error = ''; notice = '';
    try {
      await api<Challenge>('challenge', '/v1/challenges', { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey() }, body: JSON.stringify({ teamId: createTeamId, name: createName, startAt: new Date(createStart).toISOString(), endAt: new Date(createEnd).toISOString(), eligibleActivityTypes, scoringRule: { pointsPerActivity: Number(createPoints) }, badgeRules }) });
      notice = 'Challenge created.'; createOpen = false; createName = ''; createEnd = ''; createBadgeRules = ''; await load();
    } catch (e) { error = e instanceof Error ? e.message : 'Challenge could not be created.'; }
    finally { saving = false; }
  }

  async function archive(challenge: Challenge) {
    if (challenge.status === 'ARCHIVED') return;
    if (!confirm(`Archive “${challenge.name}”? Existing progress and earned badges will be preserved.`)) return;
    saving = true; error = ''; notice = '';
    try {
      await api<Challenge>('challenge', `/v1/challenges/${challenge.challengeId}/archive`, { method: 'POST' });
      notice = 'Challenge archived. Historical progress and badges are preserved.';
      await load();
    } catch (e) { error = e instanceof Error ? e.message : 'Challenge could not be archived.'; }
    finally { saving = false; }
  }
</script>

<PageHeader eyebrow="ADMINISTRATION" title="Challenge management" description="Create, review, edit and archive team challenges. This area does not expose participant wellness records.">
  <button class="button primary" onclick={() => createOpen = true}>＋ Create challenge</button>
  <a class="button secondary" href="/admin">Identity administration</a>
</PageHeader>
{#if notice}<div class="notice success" role="status">{notice}</div>{/if}
{#if error}<div class="notice warning" role="alert">{error}<button class="text-button" onclick={load}>Retry</button></div>{/if}
{#if busy}<StatePanel kind="loading" title="Loading challenges" message="Challenge configuration is loading." />
{:else if challenges.length === 0}<section class="empty-card"><h2>No challenges configured</h2><p>Challenges created by managers or administrators will appear here.</p></section>
{:else}<div class="challenge-list">{#each challenges as challenge}<article class="challenge-card">
  <div class="challenge-card-head"><div class="challenge-symbol">◇</div><div class="challenge-main"><div class="chip-row"><StatusBadge value={challenge.status}/><span class="badge neutral">{challenge.teamId}</span></div><h2>{challenge.name}</h2><p>{challenge.eligibleActivityTypes.join(' · ')}</p></div><div class="challenge-points"><strong>{challenge.pointsPerActivity}</strong><small>points / activity</small></div></div>
  <div class="challenge-card-foot"><div><span>Starts {new Date(challenge.startAt).toLocaleDateString()}</span><span>Ends {new Date(challenge.endAt).toLocaleDateString()}</span></div><div class="challenge-actions"><button class="button secondary small" onclick={() => edit(challenge)} disabled={challenge.status === 'ARCHIVED' || saving}>Edit</button><button class="button secondary small" onclick={() => archive(challenge)} disabled={challenge.status === 'ARCHIVED' || saving}>Archive</button></div></div>
</article>{/each}</div>{/if}

<Modal bind:open={createOpen} title="Create a team challenge"><form class="form-stack" onsubmit={createChallenge}>
  <label>Team<select bind:value={createTeamId} required><option value="" disabled>Select a team</option>{#each adminTeams as team}<option value={team.teamId}>{team.displayName}</option>{/each}</select></label>
  <label>Challenge name<input bind:value={createName} maxlength="120" required /></label>
  <div class="form-grid"><label>Starts<input type="datetime-local" bind:value={createStart} required /></label><label>Ends<input type="datetime-local" bind:value={createEnd} required /></label></div>
  <label>Eligible activity types<input bind:value={createTypes} required /><small>Comma-separated activity codes.</small></label>
  <label>Points per activity<input type="number" min="1" max="1000" bind:value={createPoints} required /></label>
  <label>Badge rules<input bind:value={createBadgeRules} placeholder="FIRST_STEP:10, CONSISTENT:50" /><small>Optional comma-separated CODE:threshold values.</small></label>
  <div class="form-actions"><button class="button secondary" type="button" onclick={() => createOpen = false}>Cancel</button><button class="button primary" disabled={saving || !adminTeams.length}>{saving ? 'Creating…' : 'Create challenge'}</button></div>
  {#if !adminTeams.length}<p class="form-hint">No active teams are available. Create a team in Administration first.</p>{/if}
</form></Modal>

<Modal bind:open={editOpen} title="Edit challenge"><form class="form-stack" onsubmit={save}>
  <label>Challenge name<input bind:value={name} maxlength="120" required /></label>
  {#if selected && new Date(selected.startAt) > new Date()}
    <label class="toggle-row"><span><strong>Edit full configuration</strong><small>Only allowed before the challenge starts and before anyone joins.</small></span><input type="checkbox" bind:checked={editConfiguration} /></label>
  {/if}
  {#if selected && editConfiguration && new Date(selected.startAt) > new Date()}
    <p class="form-hint">The service enforces the no-participants rule. If anyone has already joined, save the name only.</p>
    <div class="form-grid"><label>Starts<input type="datetime-local" bind:value={startAt} required /></label><label>Ends<input type="datetime-local" bind:value={endAt} required /></label></div>
    <label>Eligible activity types<input bind:value={activityTypes} required /><small>Comma-separated activity codes.</small></label>
    <label>Points per activity<input type="number" min="1" max="1000" bind:value={points} required /></label>
    <label>Badge rules<input bind:value={badgeRules} placeholder="FIRST_STEP:10, CONSISTENT:50" /><small>Optional comma-separated CODE:threshold values. Leave blank to remove all badge rules.</small></label>
  {:else}<p class="form-hint">Only the challenge name will be changed. Archived challenges cannot be edited.</p>{/if}
  <div class="form-actions"><button class="button secondary" type="button" onclick={() => editOpen = false}>Cancel</button><button class="button primary" disabled={saving}>{saving ? 'Saving…' : 'Save changes'}</button></div>
</form></Modal>
