import { useCallback, useEffect, useState } from 'react';
import { api } from './api.js';

export function useCategories() {
  const [categories, setCategories] = useState([]);
  const reload = useCallback(() => api('/api/categories').then(setCategories).catch(() => {}), []);
  useEffect(() => { reload(); }, [reload]);
  return [categories, reload];
}

export function useCurrencies() {
  const [currencies, setCurrencies] = useState({ EUR: 'Euro', USD: 'US Dollar', GBP: 'British Pound' });
  useEffect(() => { api('/api/currencies').then(setCurrencies).catch(() => {}); }, []);
  return currencies;
}
