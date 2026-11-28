<script lang="ts">
  import { api, idempotencyKey } from "$lib/api";
  import {
    canManageHabitSharing,
    shareHabitWithTeam,
  } from "$lib/habit-sharing";
  import { session } from "$lib/session.svelte";
  import type { Habit, Team } from "$lib/types";
  import PageHeader from "$lib/components/PageHeader.svelte";
  import StatePanel from "$lib/components/StatePanel.svelte";
  import Modal from "$lib/components/Modal.svelte";

  interface SharedHabit {
    habitId: string;
    teamId: string;
    title?: string;
    activityType?: string;
    cadence?: string;
    sharedAt: string;
  }

  interface SharedCollection {
    items: SharedHabit[];
    nextCursor: string | null;
  }

  let habits = $state<Habit[]>([]);
  let sharedByTeam = $state<Record<string, SharedHabit[]>>({});
  let busy = $state(true);
  let error = $state("");
  let notice = $state("");
  let modal = $state(false);
  let shareModal = $state(false);
  let editing = $state<Habit | null>(null);
  let sharingHabit = $state<Habit | null>(null);
  let shareTeamId = $state("");
  let title = $state("");
  let activityType = $state("");
  let cadence = $state("DAILY");
  let saving = $state(false);
  let filter = $state("ALL");

  let shown = $derived(
    filter === "ALL"
      ? habits
      : habits.filter((habit) => habit.activityType === filter),
  );

  let types = $derived([
    "ALL",
    ...new Set(habits.map((habit) => habit.activityType)),
  ]);

  let teams: Team[] = $derived(session.teams);
  let canShare = $derived(canManageHabitSharing(session.me?.roles ?? []));
  let sharedHabits = $derived(Object.values(sharedByTeam).flat());

  // Reload when the authenticated session or team membership changes.
  $effect(() => {
    const authenticated = session.authenticated;
    const teamIds = session.teams.map((team) => team.teamId).join(",");

    if (authenticated) {
      void load(teamIds);
    }
  });

  async function load(_teamIds?: string) {
    busy = true;
    error = "";

    try {
      habits = await api<Habit[]>("habit", "/v1/habits");
    } catch (e) {
      error = e instanceof Error ? e.message : "Habits could not be loaded.";
    }

    const results = await Promise.allSettled(
      teams.map(async (team) => ({
        teamId: team.teamId,
        collection: await api<SharedCollection>(
          "habit",
          `/v1/teams/${team.teamId}/shared-habits?limit=100`,
        ),
      })),
    );

    const next: Record<string, SharedHabit[]> = {};

    for (const result of results) {
      if (result.status === "fulfilled") {
        next[result.value.teamId] = result.value.collection.items ?? [];
      }
    }

    sharedByTeam = next;
    busy = false;
  }

  function openForm(habit?: Habit) {
    editing = habit ?? null;
    title = habit?.title ?? "";
    activityType = habit?.activityType ?? "";
    cadence = habit?.cadence ?? "DAILY";
    modal = true;
  }

  async function save(event: SubmitEvent) {
    event.preventDefault();
    saving = true;
    error = "";

    try {
      const body = JSON.stringify({
        title,
        activityType: activityType.trim().toUpperCase().replaceAll(" ", "_"),
        cadence,
      });

      if (editing) {
        await api<Habit>("habit", `/v1/habits/${editing.habitId}`, {
          method: "PATCH",
          body,
        });
      } else {
        await api<Habit>("habit", "/v1/habits", {
          method: "POST",
          headers: { "Idempotency-Key": idempotencyKey() },
          body,
        });
      }

      modal = false;
      notice = editing ? "Habit updated." : "Your new habit is ready.";
      await load();
    } catch (e) {
      error = e instanceof Error ? e.message : "Could not save your habit.";
    } finally {
      saving = false;
    }
  }

  async function remove(habit: Habit) {
    if (!confirm(`Delete “${habit.title}”? This cannot be undone.`)) {
      return;
    }

    try {
      await api<void>("habit", `/v1/habits/${habit.habitId}`, {
        method: "DELETE",
      });

      notice = "Habit deleted.";
      await load();
    } catch (e) {
      error = e instanceof Error ? e.message : "Could not delete your habit.";
    }
  }

  function openShare(habit: Habit) {
    sharingHabit = habit;
    shareTeamId = teams[0]?.teamId ?? "";
    shareModal = true;
  }

  function isShared(habitId: string, teamId: string) {
    return (sharedByTeam[teamId] ?? []).some(
      (item) => item.habitId === habitId,
    );
  }

  async function share(event: SubmitEvent) {
    event.preventDefault();

    if (!sharingHabit || !shareTeamId) return;

    saving = true;
    error = "";

    try {
      await shareHabitWithTeam(sharingHabit.habitId, shareTeamId);

      notice = "Habit shared with the selected team.";
      shareModal = false;
      await load();
    } catch (e) {
      error =
        e instanceof Error
          ? e.message
          : "Could not share this habit. Confirm you belong to the selected team.";
    } finally {
      saving = false;
    }
  }

  async function revoke(habit: Habit, teamId: string) {
    if (!confirm(`Stop sharing “${habit.title}” with this team?`)) {
      return;
    }

    try {
      await api<void>("habit", `/v1/habits/${habit.habitId}/shares/${teamId}`, {
        method: "DELETE",
      });

      notice = "Habit sharing revoked.";
      await load();
    } catch (e) {
      error = e instanceof Error ? e.message : "Could not revoke sharing.";
    }
  }
</script>

<PageHeader
  eyebrow="JUST FOR YOU"
  title="Your habits"
  description="Private goals that make room for a healthier rhythm."
>
  <button class="button primary" onclick={() => openForm()}>
    ＋ Create a habit
  </button>
</PageHeader>

{#if notice}
  <div class="notice success" role="status">
    {notice}
    <button class="dismiss" onclick={() => (notice = "")} aria-label="Dismiss"
      >×</button
    >
  </div>
{/if}

{#if error}
  <div class="notice warning" role="alert">
    {error}
    <button class="text-button" onclick={() => load()}> Retry </button>
  </div>
{/if}

<div class="filter-row">
  <span class="eyebrow">YOUR COLLECTION</span>
  <label class="filter-select">
    Filter
    <select bind:value={filter} aria-label="Filter habits by activity type">
      {#each types as type}
        <option value={type}>
          {type === "ALL" ? "All activities" : type.replaceAll("_", " ")}
        </option>
      {/each}
    </select>
  </label>
</div>

{#if busy}
  <StatePanel
    kind="loading"
    title="Loading your habits"
    message="Your private collection is on its way."
  />
{:else if shown.length === 0}
  <section class="empty-card">
    <div class="empty-art">◌</div>
    <h2>
      {habits.length
        ? "Nothing in this filter yet"
        : "Start with one small thing"}
    </h2>
    <p>
      {habits.length
        ? "Try another activity type."
        : "Create a personal habit that feels achievable. Only you can see your private habit details."}
    </p>

    {#if !habits.length}
      <button class="button primary" onclick={() => openForm()}>
        Create my first habit
      </button>
    {/if}
  </section>
{:else}
  <div class="habit-grid">
    {#each shown as habit}
      <article class="habit-card">
        <div class="habit-card-top">
          <span class="habit-icon">◌</span>
          <span class="badge neutral">
            {sharedHabits.some((item) => item.habitId === habit.habitId)
              ? "SHARED"
              : "PRIVATE"}
          </span>
        </div>

        <h2>{habit.title}</h2>
        <p>{habit.activityType.replaceAll("_", " ")}</p>

        <div class="habit-card-bottom">
          <span>{habit.cadence.replaceAll("_", " ")}</span>

          <div>
            {#if canShare}
              <button
                class="button secondary small"
                onclick={() => openShare(habit)}
                disabled={!teams.length}
              >
                Share
              </button>
            {/if}

            <button
              class="icon-button"
              aria-label={`Edit ${habit.title}`}
              onclick={() => openForm(habit)}>✎</button
            >

            <button
              class="icon-button danger-icon"
              aria-label={`Delete ${habit.title}`}
              onclick={() => remove(habit)}>⌫</button
            >
          </div>
        </div>

        {#if canShare}
          {#each teams.filter( (team) => isShared(habit.habitId, team.teamId), ) as team}
            <div class="team-progress-inline">
              <span>Shared with {team.displayName}</span>
              <button
                class="text-button"
                onclick={() => revoke(habit, team.teamId)}
              >
                Revoke
              </button>
            </div>
          {/each}
        {/if}
      </article>
    {/each}
  </div>
{/if}

{#if teams.length}
  <section class="surface-card" style="margin-top:22px">
    <div class="card-heading">
      <div>
        <span class="eyebrow">FROM YOUR TEAMS</span>
        <h2>Shared team habits</h2>
      </div>
    </div>

    {#if sharedHabits.length}
      <div class="habit-grid">
        {#each sharedHabits as shared}
          <article class="habit-card">
            <div class="habit-card-top">
              <span class="habit-icon">◌</span>
              <span class="badge neutral">TEAM SHARED</span>
            </div>

            <h2>{shared.title ?? "Shared habit"}</h2>
            <p>
              {shared.activityType?.replaceAll("_", " ") ??
                "Activity details not shared"}
            </p>

            <div class="habit-card-bottom">
              <span>
                {teams.find((team) => team.teamId === shared.teamId)
                  ?.displayName ?? "Team"}
              </span>
              <span>{shared.cadence?.replaceAll("_", " ") ?? ""}</span>
            </div>
          </article>
        {/each}
      </div>
    {:else}
      <p class="form-hint">No habits have been shared with your teams yet.</p>
    {/if}
  </section>
{/if}

<Modal
  bind:open={modal}
  title={editing ? "Edit your habit" : "Create a personal habit"}
>
  <form class="form-stack" onsubmit={save}>
    <label>
      Habit name
      <input
        required
        maxlength="120"
        bind:value={title}
        placeholder="e.g. Take a mindful walk"
      />
    </label>

    <label>
      Activity type
      <input
        required
        maxlength="64"
        bind:value={activityType}
        placeholder="e.g. WALKING"
      />
    </label>

    <label>
      Cadence
      <select bind:value={cadence}>
        <option value="DAILY">Daily</option>
        <option value="WEEKDAYS">Weekdays</option>
        <option value="WEEKLY">Weekly</option>
        <option value="FLEXIBLE">Flexible</option>
      </select>
    </label>

    <p class="form-hint">
      Habits are private by default. You choose which team receives the fields
      you share.
    </p>

    <div class="form-actions">
      <button
        class="button secondary"
        type="button"
        onclick={() => (modal = false)}
      >
        Cancel
      </button>

      <button class="button primary" disabled={saving}>
        {saving ? "Saving…" : editing ? "Save changes" : "Create habit"}
      </button>
    </div>
  </form>
</Modal>

<Modal bind:open={shareModal} title="Share habit with a team">
  <form class="form-stack" onsubmit={share}>
    <p>
      Share <strong>{sharingHabit?.title}</strong> with one of your teams. The shared
      fields are title, activity type and cadence.
    </p>

    <label>
      Team
      <select bind:value={shareTeamId} required>
        <option value="" disabled>Select a team</option>
        {#each teams as team}
          <option value={team.teamId}>
            {team.displayName}
            {isShared(sharingHabit?.habitId ?? "", team.teamId)
              ? " (already shared)"
              : ""}
          </option>
        {/each}
      </select>
    </label>

    <div class="form-actions">
      <button
        class="button secondary"
        type="button"
        onclick={() => (shareModal = false)}
      >
        Cancel
      </button>

      <button
        class="button primary"
        disabled={saving ||
          !shareTeamId ||
          isShared(sharingHabit?.habitId ?? "", shareTeamId)}
      >
        {saving ? "Sharing…" : "Share habit"}
      </button>
    </div>
  </form>
</Modal>
