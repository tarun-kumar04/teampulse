<script lang="ts">
  let { open = $bindable(false), title, children }: { open: boolean; title: string; children: import('svelte').Snippet } = $props();
</script>
{#if open}
  <div class="modal-backdrop" role="presentation" onclick={(event) => { if (event.target === event.currentTarget) open = false; }}>
    <div class="modal" role="dialog" aria-modal="true" aria-labelledby="modal-title">
      <header><h2 id="modal-title">{title}</h2><button class="icon-button" aria-label="Close dialog" onclick={() => open = false}>×</button></header>
      {@render children()}
    </div>
  </div>
{/if}
