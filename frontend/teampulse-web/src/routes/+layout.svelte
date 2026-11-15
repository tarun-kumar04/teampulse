<script lang="ts">
  import "../app.css";
  import { page } from "$app/state";
  import { goto } from "$app/navigation";
  import { authGateState, canVisit, visibleNavigation } from "$lib/navigation";
  import { listenForUnauthorized, session } from "$lib/session.svelte";
  import { onMount } from "svelte";
  let { children } = $props();
  let ready = $state(false);
  let gateState = $derived(
    authGateState(
      page.url.pathname === "/login",
      !session.restored,
      session.authenticated,
    ),
  );
  let unauthorized = $derived(
    session.authenticated &&
      !canVisit(page.url.pathname, session.me?.roles ?? []),
  );

  onMount(() => {
    void registerStencilComponents();
    void initializeSession();
    return listenForUnauthorized(() => {
      if (page.url.pathname !== "/login") void goto("/login");
    });
  });

  async function registerStencilComponents() {
    const { defineCustomElements } = await import("teampulse-ui/loader");
    await defineCustomElements();
  }

  async function initializeSession() {
    await session.restore();

    const publicRoute = page.url.pathname === "/login";

    if (!session.authenticated && !publicRoute) {
      await goto("/login");
    }
    ready = true;
  }

  function signOut() {
    session.clear();
    void goto("/login");
  }
</script>

<svelte:head
  ><title>TeamPulse — Make wellbeing a team habit</title><meta
    name="description"
    content="A calmer way to build healthy habits and celebrate progress together."
  /></svelte:head
>
{#if gateState === "public"}
  {@render children()}
{:else if !ready || gateState === "loading" || gateState === "redirect"}
  <main class="auth-shell">
    <div class="pulse-mark">✳</div>
    <p>Preparing your workspace…</p>
  </main>
{:else if unauthorized}
  <main class="auth-shell">
    <div class="auth-card">
      <span class="eyebrow">PRIVATE BY DESIGN</span>
      <h1>That view isn't available</h1>
      <p>
        Your role doesn't permit this page. Personal wellness information stays
        private.
      </p>
      <a
        class="button primary"
        href={session.me?.roles.includes("ADMIN") &&
        !session.me.roles.some(
          (role) => role === "EMPLOYEE" || role === "MANAGER",
        )
          ? "/admin/overview"
          : "/dashboard"}>Return to overview</a
      >
    </div>
  </main>
{:else}
  <div class="app-shell">
    <aside class="sidebar">
      <a
        class="brand"
        href={session.me?.roles.includes("ADMIN") &&
        !session.me.roles.some(
          (role) => role === "EMPLOYEE" || role === "MANAGER",
        )
          ? "/admin/overview"
          : "/dashboard"}
        ><span class="brand-icon">✳</span><span
          >team<span class="brand-light">pulse</span></span
        ></a
      >
      <div class="workspace-label">WORKSPACE</div>
      <nav aria-label="Main navigation">
        {#each visibleNavigation(session.me?.roles ?? []) as item}<a
            class:active={page.url.pathname === item.href}
            href={item.href}
            ><span class="nav-dot"
              >{item.label === "Overview"
                ? "⌂"
                : item.label === "My habits"
                  ? "◌"
                  : item.label === "Challenges"
                    ? "◇"
                    : item.label === "My insights"
                      ? "⌁"
                      : item.label === "Team insights"
                        ? "▤"
                        : item.label === "Notifications"
                          ? "♧"
                          : item.label === "Overview"
                            ? "⌂"
                            : "⚙"}</span
            >{item.label}</a
          >{/each}
      </nav>
      <div class="sidebar-bottom">
        <div class="privacy-note">
          <span>◈</span>
          <div>
            <strong>Your wellbeing, your rules</strong><small
              >Personal data is always private.</small
            >
          </div>
        </div>
        <div class="profile">
          <div class="avatar">
            {session.me?.employeeId.slice(0, 2).toUpperCase()}
          </div>
          <div class="profile-info">
            <strong>My account</strong><small
              >{(session.me?.roles ?? []).join(" · ")}</small
            >
          </div>
          <button class="icon-button" aria-label="Sign out" onclick={signOut}
            >↗</button
          >
        </div>
      </div>
    </aside>
    <main class="main-area">
      <header class="topbar">
        <div class="breadcrumb">
          TeamPulse <span>/</span>
          <strong>{page.url.pathname.split("/")[1] || "Overview"}</strong>
        </div>
        <div class="topbar-right">
          <span class="secure-indicator"><i></i> Secure workspace</span
          >{#if session.me?.roles.some((role) => role === "EMPLOYEE" || role === "MANAGER")}<a
              class="icon-button notification-link"
              href="/notifications"
              aria-label="Notifications">♧</a
            >{/if}
        </div>
      </header>
      <div class="content">{@render children()}</div>
    </main>
  </div>
{/if}
