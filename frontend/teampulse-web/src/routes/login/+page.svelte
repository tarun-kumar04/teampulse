<script lang="ts">
  import { session } from "$lib/session.svelte";
  import { goto } from "$app/navigation";

  let error = $state("");
  let busy = $state(false);
  let username = $state("");
  let password = $state("");

  async function signIn(event: SubmitEvent) {
    event.preventDefault();
    error = "";
    busy = true;

    try {
      await session.login(username.trim(), password);
      password = "";
      const destination =
        session.me?.roles.includes("ADMIN") &&
        !session.me.roles.some(
          (role) => role === "EMPLOYEE" || role === "MANAGER",
        )
          ? "/admin/overview"
          : "/dashboard";
      await goto(destination);
    } catch (reason) {
      error =
        reason instanceof Error
          ? reason.message
          : "Sign-in could not be completed. Please try again.";
    } finally {
      busy = false;
    }
  }
</script>

<svelte:head>
  <title>Sign in — TeamPulse</title>
</svelte:head>

<main class="login-page">
  <div class="login-art">
    <div class="art-orbit orbit-one"></div>
    <div class="art-orbit orbit-two"></div>

    <div class="art-copy">
      <span class="brand-icon">✳</span>
      <span class="eyebrow">WELLBEING, TOGETHER</span>
      <h1>Small steps.<br />Stronger teams.</h1>
      <p>
        Build habits that fit your life. Celebrate progress, not perfection.
      </p>

      <div class="art-dots">
        <span></span>
        <span></span>
        <span></span>
      </div>
    </div>

    <div class="art-foot">A healthier rhythm starts here.</div>
  </div>

  <section class="login-panel">
    <div class="login-top-brand">
      <span class="brand-icon">✳</span> teampulse
    </div>

    <div class="login-content">
      <span class="eyebrow">YOUR SPACE TO GROW</span>

      <h2>Welcome to<br />TeamPulse</h2>

      <p class="login-intro">
        Sign in with your organization account to continue to your private
        wellbeing workspace.
      </p>

      {#if error}
        <div class="inline-error" role="alert" aria-live="assertive">
          {error}
        </div>
      {/if}

      <form onsubmit={signIn} aria-busy={busy}>
        <label for="username">Username</label>
        <input
          id="username"
          name="username"
          type="text"
          bind:value={username}
          autocomplete="username"
          required
          disabled={busy}
          aria-invalid={Boolean(error)}
        />

        <label for="password">Password</label>
        <input
          id="password"
          name="password"
          type="password"
          bind:value={password}
          autocomplete="current-password"
          required
          disabled={busy}
          aria-invalid={Boolean(error)}
        />

        <button
          class="button primary full-width"
          type="submit"
          disabled={busy || !username.trim() || !password}
        >
          {busy ? "Signing in…" : "Sign in"}
          <span aria-hidden="true">→</span>
        </button>
      </form>

      <div class="login-divider">
        <span></span>
        SECURE ACCESS
        <span></span>
      </div>

      <div class="login-assurance">
        <span>♢</span>
        <p>
          Your personal habits and wellness data are visible only to you.
          Managers see team-level aggregates only.
        </p>
      </div>
    </div>

    <footer>
      By continuing, you agree to your organization’s sign-in policies.
    </footer>
  </section>
</main>

<style>
  .login-content form {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
    width: 100%;
    margin-top: 20px;
  }

  .login-content label {
    display: grid;
    gap: 7px;
    width: 100%;
    color: #53645a;
    font-size: 12px;
    font-weight: 600;
  }

  .login-content input {
    display: block;
    width: 100%;
    min-width: 0;
    height: 46px;
    padding: 0 13px;
    border: 1px solid #dfe6df;
    border-radius: 8px;
    background: #fff;
    color: #24322e;
    font-size: 13px;
    line-height: 1.4;
    transition:
      border-color 150ms ease,
      box-shadow 150ms ease;
  }

  .login-content input:focus-visible {
    border-color: #5b8d6a;
    outline: none;
    box-shadow: 0 0 0 3px rgba(91, 141, 106, 0.16);
  }

  .login-content input:disabled {
    cursor: wait;
    background: #f6f8f5;
  }

  .login-content form button {
    width: 100%;
    min-height: 46px;
    margin-top: 9px;
  }

  @media (max-width: 760px) {
    .login-content {
      width: min(100%, 400px);
    }
  }
</style>
