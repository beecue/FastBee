/// <reference types="vite/client" />
interface ImportMetaEnv { readonly VITE_APP_BASE_API?: string; readonly VITE_APP_BAIDU_AK?: string; }
interface ImportMeta { readonly env: ImportMetaEnv; }
