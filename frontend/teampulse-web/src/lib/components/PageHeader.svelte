<script lang="ts">
  let { eyebrow, title, description, children }: { eyebrow: string; title: string; description: string; children?: import('svelte').Snippet } = $props();
</script>
<div class="page-header"><div><span class="eyebrow">{eyebrow}</span><h1>{title}</h1><p>{description}</p></div>{#if children}<div class="header-actions">{@render children()}</div>{/if}</div>
