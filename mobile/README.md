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

La carte du détail nécessite `VITE_HERE_API_KEY` dans l'environnement de build
mobile (ou dans un fichier `.env.local` du dossier `mobile`). Cette clé est
embarquée dans l'application : utilisez une clé HERE dédiée aux cartes,
restreinte selon les possibilités offertes par HERE, et jamais une clé privée
du backend. La carte et le chargement du SDK nécessitent Internet.
Si le fond de carte reste blanc, vérifiez également les droits de la clé pour
le service de cartes HERE et ses restrictions d'origine.

Après chaque modification de l'application mobile, depuis le dossier `mobile` :

```sh
npm run build
npx cap sync android
```

Dans Android Studio, lancez à nouveau l'application sur l'émulateur ou le téléphone.
Un simple rafraîchissement du navigateur ne met pas à jour l'application Android.

### Tester la connexion conducteur

La connexion envoie le login et le mot de passe au backend. Les comptes chauffeur
utilisent le rôle `DRIVER` et reçoivent un jeton après vérification du mot de
passe. Les comptes opérateur conservent leur email actuel comme login, mais ne
peuvent pas ouvrir l'application chauffeur.

Avant le premier lancement avec une base existante, sauvegardez-la puis exécutez
la migration `backend/src/main/resources/db/manual/2026-12-24-unify-driver-user-accounts.sql`.
Les comptes chauffeur issus de cette migration sont créés sans mot de passe et
ne peuvent pas encore se connecter. Pour les nouveaux chauffeurs, le mot de
passe initial est identique au login généré et son hash est enregistré en base.
La modification du mot de passe chauffeur n'est pas encore disponible. Si le
login change lors d'une modification du nom, le mot de passe reste inchangé.
Les sessions déjà ouvertes devront se reconnecter après le déploiement, car les
nouveaux jetons contiennent le rôle du compte.

Un mot de passe identique au login est facilement devinable : ne pas utiliser ce
fonctionnement en production avant de prévoir un mécanisme sûr de définition
et de changement du mot de passe.

Sur l'ordinateur, démarrez le backend avec la base de données habituelle et
définissez `JWT_SECRET` avec une clé aléatoire d'au moins 32 octets. Ne la
commitez pas. Autorisez aussi l'origine du navigateur de développement
(PowerShell) :

```powershell
$env:JWT_SECRET = "<clé aléatoire>"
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
