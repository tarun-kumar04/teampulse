<script lang="ts">
  let { label, value, note = '', tone = 'mint' }: { label: string; value: string | number; note?: string; tone?: 'mint' | 'peach' | 'lavender' } = $props();
</script>
<article class={`metric-card ${tone}`}><p>{label}</p><strong>{value}</strong>{#if note}<span>{note}</span>{/if}</article>
