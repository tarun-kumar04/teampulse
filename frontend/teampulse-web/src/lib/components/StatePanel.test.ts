import { render, screen } from '@testing-library/svelte';
import { describe, expect, it } from 'vitest';
import StatePanel from './StatePanel.svelte';

describe('StatePanel', () => {
  it('announces loading state accessibly', () => {
    render(StatePanel, { props: { kind: 'loading', title: 'Loading dashboard', message: 'Your data is on its way.' } });
    expect(screen.getByText('Loading dashboard').closest('[aria-live]')?.getAttribute('aria-live')).toBe('polite');
    expect(screen.getByText('Loading dashboard').textContent).toBe('Loading dashboard');
  });
});
