import { createI18n } from 'vue-i18n';
import zh from './zh-CN.json';
import en from './en-US.json';
import type { Locale, Translator } from '../types';
export function normalizeLocale(value: unknown): Locale {
  return typeof value === 'string' && ['en', 'en-us'].includes(value.trim().toLowerCase()) ? 'en-US' : 'zh-CN';
}
export function createAppI18n(language: unknown = 'zh-CN') {
  return createI18n({ legacy: false, locale: normalizeLocale(language), fallbackLocale: 'zh-CN', messages: { 'zh-CN': zh, 'en-US': en }, missingWarn: false, fallbackWarn: false });
}
export type AppI18n = ReturnType<typeof createAppI18n>;
export function translator(i18n: AppI18n): Translator { return (key, params) => params ? i18n.global.t(key, params) : i18n.global.t(key); }
