<script lang="ts">
  import { onMount } from 'svelte';
  import { api } from '$lib/api';
  import type { Team } from '$lib/types';
  import PageHeader from '$lib/components/PageHeader.svelte';
  import MetricCard from '$lib/components/MetricCard.svelte';
  import StatePanel from '$lib/components/StatePanel.svelte';
  let teams = $state<Team[]>([]);
  let busy = $state(true);
  let error = $state('');
  async function load() {
    busy = true; error = '';
    try { teams = await api<Team[]>('identity', '/v1/admin/teams'); }
    catch (reason) { error = reason instanceof Error ? reason.message : 'Administrative overview could not be loaded.'; }
    finally { busy = false; }
  }
  onMount(() => { void load(); });
</script>
<PageHeader eyebrow="ADMINISTRATIVE WORKSPACE" title="Overview" description="A high-level view of identity and team configuration. Personal wellness information is intentionally excluded.">
  <a class="button secondary" href="/admin">Administration</a>
  <a class="button primary" href="/admin/challenges">Challenge management</a>
</PageHeader>
{#if busy}<StatePanel kind="loading" title="Loading administration overview" message="Reading administrative team metadata." />
{:else if error}<div class="notice warning" role="alert">{error}<button class="text-button" onclick={load}>Retry</button></div>
{:else}
  <div class="admin-disclaimer"><span>◈</span><div><strong>Administrative access is not wellness access.</strong><p>This overview contains only team configuration metadata. It does not load employee habits, activities, streaks, badges or personal insights.</p></div></div>
  <div class="metric-grid"><MetricCard label="Active teams" value={teams.length} note="Identity configuration" /><MetricCard label="Administrative areas" value="2" note="Identity and challenges" /><MetricCard label="Wellness records" value="Restricted" note="Not available to administrators" tone="lavender" /></div>
  <section class="surface-card"><div class="card-heading"><div><span class="eyebrow">ORGANIZATION</span><h2>Active teams</h2></div><a class="text-link" href="/admin">Manage teams →</a></div>
    {#if teams.length}<div class="challenge-list">{#each teams as team}<article class="challenge-card"><div class="challenge-card-head"><div class="challenge-symbol">▦</div><div class="challenge-main"><h2>{team.displayName}</h2><p>{team.teamId}</p></div><span class="badge neutral">ACTIVE</span></div></article>{/each}</div>{:else}<p class="form-hint">No active teams have been created yet.</p>{/if}
  </section>
{/if}
