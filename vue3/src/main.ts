import { createApp } from 'vue';
import { createPinia } from 'pinia';
import ElementPlus, { ElLoading, ElMessage } from 'element-plus';
import 'element-plus/dist/index.css';
import 'element-plus/theme-chalk/dark/css-vars.css';
import './styles.scss';
import App from './App.vue';
import { BrowserStorage } from './utils/storage';
import { createServices, SERVICES } from './core/services';
import { createAppRouter } from './router';
import { installGuards } from './router/guard';
import { installPermissions } from './directives/permission';
const app = createApp(App), pinia = createPinia(), { router, routes } = createAppRouter();
const services = createServices({ pinia, router, routes, storage: new BrowserStorage(), baseURL: import.meta.env.VITE_APP_BASE_API || '/prod-api',
  ui: { error: message => { ElMessage.error(message); }, success: message => { ElMessage.success(message); }, warning: message => { ElMessage.warning(message); },
    loading: () => ElLoading.service({ lock: true }),
    save: (blob, name) => { const url = URL.createObjectURL(blob), link = document.createElement('a'); link.href = url; link.download = name; link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000); },
  },
});
document.documentElement.lang = services.preferences.language;
document.documentElement.classList.toggle('dark', services.preferences.dark);
installGuards(router, services); installPermissions(app, services);
app.use(pinia).use(router).use(services.i18n).use(ElementPlus).provide(SERVICES, services).mount('#app');
