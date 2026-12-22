# mobile

This template should help get you started developing with Vue 3 in Vite.

## Recommended IDE Setup

[VS Code](https://code.visualstudio.com/) + [Vue (Official)](https://marketplace.visualstudio.com/items?itemName=Vue.volar) (and disable Vetur).

## Recommended Browser Setup

- Chromium-based browsers (Chrome, Edge, Brave, etc.):
  - [Vue.js devtools](https://chromewebstore.google.com/detail/vuejs-devtools/nhdogjmejiglipccpnnnanhbledajbpd)
  - [Turn on Custom Object Formatter in Chrome DevTools](http://bit.ly/object-formatters)
- Firefox:
  - [Vue.js devtools](https://addons.mozilla.org/en-US/firefox/addon/vue-js-devtools/)
  - [Turn on Custom Object Formatter in Firefox DevTools](https://fxdx.dev/firefox-devtools-custom-object-formatters/)

## Type Support for `.vue` Imports in TS

TypeScript cannot handle type information for `.vue` imports by default, so we replace the `tsc` CLI with `vue-tsc` for type checking. In editors, we need [Volar](https://marketplace.visualstudio.com/items?itemName=Vue.volar) to make the TypeScript language service aware of `.vue` types.

## Customize configuration

See [Vite Configuration Reference](https://vite.dev/config/).

## Project Setup

```sh
npm install
```

### Compile and Hot-Reload for Development

```sh
npm run dev
```

### Type-Check, Compile and Minify for Production

```sh
npm run build
```

### Mettre à jour l'application Android

Après chaque modification de l'application mobile, depuis le dossier `mobile` :

```sh
npm run build
npx cap sync android
```

Dans Android Studio, lancez à nouveau l'application sur l'émulateur ou le téléphone.
Un simple rafraîchissement du navigateur ne met pas à jour l'application Android.

### Tester la connexion conducteur

Cet accès temporaire vérifie uniquement que le login existe en base. Il ne prouve
pas l'identité du conducteur, ne crée pas de session authentifiée et ne doit pas
être activé en production.

Sur l'ordinateur, démarrez le backend avec la base de données habituelle et ces
variables d'environnement (PowerShell) :

```powershell
$env:APP_MOBILE_DRIVER_LOGIN_ENABLED = "true"
$env:CORS_ALLOWED_ORIGINS = "http://localhost:5173,http://localhost"
```

Le backend écoute par défaut sur le port 8080. Après une modification de ces
variables, redémarrez-le. Pour le navigateur, `npm run dev` utilise un proxy vers
ce port ; redémarrez aussi Vite après modification de sa configuration.

L'application Android compilée utilise par défaut `http://10.0.2.2:8080` pour
l'émulateur. Pour un téléphone physique connecté en USB, autorisez le débogage USB,
puis exécutez `adb reverse tcp:8080 tcp:8080`. Avant de compiler et synchroniser
le mobile, définissez dans le même terminal :

```powershell
$env:VITE_API_BASE_URL = "http://localhost:8080"
npm run build
npx cap sync android
```

Relancez ensuite l'application depuis Android Studio. Pour revenir à l'émulateur,
supprimez cette variable (`Remove-Item Env:VITE_API_BASE_URL`), puis recompilez et
synchronisez de nouveau. HTTP est autorisé uniquement dans la version Android de
débogage ; une version de production nécessite HTTPS et une vraie authentification.
