<script lang="ts">
  import { onMount } from "svelte";
  import { api } from "$lib/api";
  import { updateNotificationPreferences } from "$lib/notification-preferences";
  import type { Notification, NotificationPreference } from "$lib/types";
  import PageHeader from "$lib/components/PageHeader.svelte";
  import StatusBadge from "$lib/components/StatusBadge.svelte";
  import StatePanel from "$lib/components/StatePanel.svelte";
  import {
    buildPreferenceUpdate,
    isIanaTimeZone,
    searchTimeZones,
    TIME_ZONE_OPTIONS,
  } from "$lib/time-zones";

  let preference = $state<NotificationPreference | null>(null);
  let notifications = $state<Notification[]>([]);
  let busy = $state(true);
  let error = $state("");
  let saving = $state(false);
  let notice = $state("");
  let quietStart = $state("");
  let quietEnd = $state("");
  let quietZone = $state("");
  let savedQuietStart = $state("");
  let savedQuietEnd = $state("");
  let savedQuietZone = $state("");
  let timezoneSearch = $state("");
  let matchingTimeZones = $derived(searchTimeZones(timezoneSearch));
  let savedZoneOption = $derived(
    TIME_ZONE_OPTIONS.find(({ value }) => value === quietZone),
  );
  let currentZoneIsVisible = $derived(
    matchingTimeZones.some(({ value }) => value === quietZone),
  );

  async function load() {
    busy = true;
    error = "";
    const results = await Promise.allSettled([
      api<NotificationPreference>(
        "notification",
        "/v1/me/notification-preferences",
      ),
      api<Notification[]>(
        "notification",
        "/v1/me/notifications?limit=50&offset=0",
      ),
    ]);

    if (results[0].status === "fulfilled") {
      preference = results[0].value;
      quietStart = savedQuietStart = preference.quietStart ?? "";
      quietEnd = savedQuietEnd = preference.quietEnd ?? "";
      quietZone = savedQuietZone = preference.quietZone ?? "";
    } else {
      error = "Notification preferences are unavailable.";
    }

    if (results[1].status === "fulfilled") {
      notifications = results[1].value;
    } else {
      error = "Notification history is unavailable.";
    }
    busy = false;
  }

  onMount(() => {
    void load();
  });

  async function save() {
    if (!preference) return;
    const quietChanged =
      quietStart !== savedQuietStart ||
      quietEnd !== savedQuietEnd ||
      quietZone !== savedQuietZone;
    const preserveLegacyZone = Boolean(
      quietZone && !isIanaTimeZone(quietZone) && !quietChanged,
    );
    let body: ReturnType<typeof buildPreferenceUpdate>;

    try {
      body = buildPreferenceUpdate(
        preference.localOptIn,
        quietStart,
        quietEnd,
        quietZone,
        preserveLegacyZone,
      );
    } catch (reason) {
      error =
        reason instanceof Error
          ? reason.message
          : "Preferences could not be saved.";
      return;
    }

    saving = true;
    error = "";
    try {
      preference = await updateNotificationPreferences(body);
      quietStart = savedQuietStart = preference.quietStart ?? "";
      quietEnd = savedQuietEnd = preference.quietEnd ?? "";
      quietZone = savedQuietZone = preference.quietZone ?? "";
      notice = "Your preferences are saved.";
    } catch (reason) {
      error =
        reason instanceof Error
          ? reason.message
          : "Preferences could not be saved.";
    } finally {
      saving = false;
    }
  }

  async function markRead(item: Notification) {
    try {
      await api<void>("notification", `/v1/me/notifications/${item.id}/read`, {
        method: "PATCH",
      });
      notifications = notifications.map((notification) =>
        notification.id === item.id
          ? { ...notification, readAt: new Date().toISOString() }
          : notification,
      );
    } catch (reason) {
      error =
        reason instanceof Error
          ? reason.message
          : "Could not mark this notification as read.";
    }
  }
</script>

<PageHeader
  eyebrow="YOUR NOTIFICATIONS"
  title="A little nudge, on your terms."
  description="Choose local reminders and quiet hours. Notification history is visible only to you."
/>

{#if notice}
  <div class="notice success" role="status">
    {notice}<button
      class="dismiss"
      onclick={() => (notice = "")}
      aria-label="Dismiss">×</button
    >
  </div>
{/if}
{#if error}
  <div class="notice warning" role="alert">
    {error}<button class="text-button" onclick={load}>Retry</button>
  </div>
{/if}

{#if busy}
  <StatePanel
    kind="loading"
    title="Loading your preferences"
    message="Your private notification settings are loading."
  />
{:else}
  <div class="settings-grid">
    <section class="surface-card preference-card">
      <div class="card-heading">
        <div>
          <span class="eyebrow">YOUR CHOICE</span>
          <h2>Reminder preferences</h2>
        </div>
        <span class="preference-icon">♧</span>
      </div>
      <label class="toggle-row">
        <span
          ><strong>Local reminders</strong><small
            >Receive approved reminders on this channel.</small
          ></span
        >
        <input
          type="checkbox"
          bind:checked={preference!.localOptIn}
          aria-label="Enable local reminders"
        />
      </label>
      <div class="form-grid">
        <label
          >Quiet hours begin<input type="time" bind:value={quietStart} /></label
        >
        <label>Quiet hours end<input type="time" bind:value={quietEnd} /></label
        >
      </div>
      <label class="timezone-search-label">
        Find a time zone
        <input
          class="timezone-search"
          type="search"
          bind:value={timezoneSearch}
          autocomplete="off"
          placeholder="Search by place or IANA identifier"
          aria-label="Search time zones by location or identifier"
        />
      </label>
      <label>
        Time zone
        <select bind:value={quietZone} aria-describedby="timezone-help">
          <option value="">Choose a time zone</option>
          {#if quietZone && !currentZoneIsVisible}
            <option value={quietZone}>
              {savedZoneOption?.label ??
                `Saved value unavailable: ${quietZone}`}
            </option>
          {/if}
          {#each matchingTimeZones as timezone (timezone.value)}
            <option value={timezone.value}>{timezone.label}</option>
          {/each}
        </select>
      </label>
      <p class="form-hint" id="timezone-help">
        {#if quietZone && !isIanaTimeZone(quietZone)}
          This saved time zone is no longer in the supported list. It is
          preserved until you choose a replacement.
        {:else}
          Search by location or identifier, then choose a time zone. The
          selected IANA identifier is saved.
        {/if}
        Set all three quiet-hour values together, or leave all blank to clear them.
        Notification content is kept minimal.
      </p>
      <button class="button primary" onclick={save} disabled={saving}>
        {saving ? "Saving…" : "Save preferences"}
      </button>
    </section>

    <section class="surface-card notification-history">
      <div class="card-heading">
        <div>
          <span class="eyebrow">PRIVATE TO YOU</span>
          <h2>Recent notifications</h2>
        </div>
        <span class="history-count">{notifications.length}</span>
      </div>
      {#if notifications.length}
        <ul class="notification-list">
          {#each notifications as item (item.id)}
            <li class:unread={!item.readAt}>
              <div class="notification-icon">{item.readAt ? "✓" : "•"}</div>
              <div class="notification-body">
                <strong>{item.templateKey.replaceAll("_", " ")}</strong>
                <small>{new Date(item.createdAt).toLocaleString()}</small>
                <StatusBadge value={item.status} />
              </div>
              {#if !item.readAt}<button
                  class="text-button"
                  onclick={() => markRead(item)}>Mark read</button
                >{/if}
            </li>
          {/each}
        </ul>
      {:else}
        <div class="quiet-empty">
          <span>♧</span>
          <p>No notifications yet.</p>
        </div>
      {/if}
    </section>
  </div>
{/if}

<style>
  .timezone-search-label {
    display: grid;
    gap: 7px;
  }

  .timezone-search,
  .preference-card select {
    width: 100%;
    min-height: 40px;
    padding: 8px 11px;
    border: 1px solid #e1e7e0;
    border-radius: 8px;
    background: #fff;
    color: #34443a;
    font: inherit;
  }

  .timezone-search:focus-visible,
  .preference-card select:focus-visible {
    border-color: #5b8d6a;
    outline: 3px solid rgba(91, 141, 106, 0.16);
  }
</style>
