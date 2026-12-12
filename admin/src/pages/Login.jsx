import { useState } from 'react';

export function Login({ onLogin, error }) {
  const [token, setToken] = useState('');

  return (
    <div className="login-wrap">
      <form
        className="login-card"
        onSubmit={(e) => {
          e.preventDefault();
          onLogin(token);
        }}
      >
        <h1>Sales Helper Admin</h1>
        <p className="muted">Введите токен из `SALES_ADMIN_TOKEN`</p>
        <input
          type="password"
          value={token}
          onChange={(e) => setToken(e.target.value)}
          placeholder="Bearer token"
          autoFocus
        />
        {error && <div className="error">{error}</div>}
        <button type="submit">Войти</button>
      </form>
    </div>
  );
}
