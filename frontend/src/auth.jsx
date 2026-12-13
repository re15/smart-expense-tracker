import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { api, TOKEN_KEY } from './api.js';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(() => Boolean(localStorage.getItem(TOKEN_KEY)));

  const logout = useCallback(() => {
    localStorage.removeItem(TOKEN_KEY);
    setUser(null);
  }, []);

  useEffect(() => {
    const onExpired = () => setUser(null);
    window.addEventListener('set:logout', onExpired);
    if (localStorage.getItem(TOKEN_KEY)) {
      api('/api/auth/me')
        .then(setUser)
        .catch(() => logout())
        .finally(() => setLoading(false));
    }
    return () => window.removeEventListener('set:logout', onExpired);
  }, [logout]);

  const authenticate = async (path, body) => {
    const res = await api(path, { method: 'POST', body });
    localStorage.setItem(TOKEN_KEY, res.token);
    setUser(res.user);
    return res.user;
  };

  const value = {
    user,
    loading,
    login: (email, password) => authenticate('/api/auth/login', { email, password }),
    register: (data) => authenticate('/api/auth/register', data),
    logout,
    setUser,
  };
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export const useAuth = () => useContext(AuthContext);
