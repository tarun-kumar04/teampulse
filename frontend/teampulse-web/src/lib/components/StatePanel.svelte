<script lang="ts">
  let { kind = 'empty', title, message, action }: { kind?: 'empty' | 'error' | 'loading'; title: string; message: string; action?: () => void } = $props();
</script>
<section class="state-panel" aria-live={kind === 'loading' ? 'polite' : 'assertive'}>
  <span class="state-icon" aria-hidden="true">{kind === 'loading' ? '◌' : kind === 'error' ? '!' : '↗'}</span>
  <h2>{title}</h2><p>{message}</p>
  {#if action}<button class="button secondary" onclick={action}>Try again</button>{/if}
</section>
