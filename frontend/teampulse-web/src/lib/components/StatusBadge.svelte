<script lang="ts">
  let { value }: { value: string } = $props();
  let tone = $derived(value.toLowerCase().includes('read') || value.toLowerCase() === 'active' ? 'success' : value.toLowerCase().includes('pending') ? 'warning' : 'neutral');
</script>
<span class={`badge ${tone}`}>{value.replaceAll('_', ' ')}</span>
