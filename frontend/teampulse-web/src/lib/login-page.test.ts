import { render, screen } from '@testing-library/svelte';
import { describe, expect, it } from 'vitest';
import LoginPage from '../routes/login/+page.svelte';

describe('login form layout semantics', () => {
  it('renders stacked, full-width credential fields and a password input', () => {
    const { container } = render(LoginPage);
    const username = screen.getByLabelText('Username');
    const password = screen.getByLabelText('Password');
    const form = container.querySelector('form');

    expect(username.tagName).toBe('INPUT');
    expect(username.getAttribute('type')).toBe('text');
    expect(password.tagName).toBe('INPUT');
    expect(password.getAttribute('type')).toBe('password');
    expect(form?.querySelectorAll('label')).toHaveLength(2);
    expect(form?.querySelector('button[type="submit"]')).toBeTruthy();
    expect(container.querySelector('.login-art')).toBeTruthy();
  });
});
