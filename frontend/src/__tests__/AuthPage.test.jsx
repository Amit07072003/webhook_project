import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import AuthPage from '../pages/AuthPage';
import { authService } from '../services/authService';

describe('AuthPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('shows validation errors for invalid login input', async () => {
    render(<AuthPage onAuthenticated={vi.fn()} />);

    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }));

    expect(await screen.findByText('Valid email is required')).toBeInTheDocument();
    expect(screen.getByText('Password must be at least 8 characters')).toBeInTheDocument();
  });

  it('disables submit while logging in and calls onAuthenticated', async () => {
    let resolveLogin;
    vi.spyOn(authService, 'login').mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveLogin = resolve;
        })
    );
    const onAuthenticated = vi.fn();

    render(<AuthPage onAuthenticated={onAuthenticated} />);

    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'alice@example.com' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'strongPass123' } });

    const submitBtn = screen.getByRole('button', { name: 'Sign In' });
    fireEvent.click(submitBtn);

    expect(screen.getByRole('button', { name: 'Please wait...' })).toBeDisabled();

    resolveLogin({ user: { id: 'u1', name: 'Alice', email: 'alice@example.com' } });
    await waitFor(() => expect(onAuthenticated).toHaveBeenCalledTimes(1));
  });
});
