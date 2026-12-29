# Application mobile OptiRoute

## Objectif

Créer une application Android autonome destinée aux chauffeurs. Elle ne doit
pas afficher le site web : elle possède sa propre interface et communique avec
le backend Spring Boot commun.

## Besoins

- Consulter les trajets attribués, principalement ceux de la journée.
- Voir le tracé sur une carte lorsque le réseau est disponible.
- Consulter les étapes, adresses, horaires et autres détails utiles.
- Prendre et transmettre des photos ou des documents.
- Envoyer des demandes, notamment de congés.
- Proposer une interface rapide, lisible et adaptée au tactile.

Le guidage GPS en temps réel n'est pas nécessaire. L'affichage éventuel des
manœuvres structurées du trajet est à étudier ; ce n'est pas du guidage GPS.

## Architecture recommandée

- Application mobile séparée dans [`mobile/`](../mobile/) : Vue 3, TypeScript,
  Vue Router, Pinia et Capacitor.
- Android Studio pour compiler et tester l'application Android.
- Backend Spring Boot existant, avec des API adaptées aux chauffeurs.
- Échanges HTTPS entre l'application et le backend.

Le projet mobile et sa configuration Capacitor existent déjà. L'application peut
réutiliser certains types et appels API du site, mais son interface doit être
conçue spécialement pour les chauffeurs.

## Fonctionnement hors ligne

- Synchroniser à l'avance tous les trajets utiles de la journée, pas seulement
  ceux déjà ouverts, ainsi que les trajets actifs sur plusieurs jours.
- Conserver localement les informations nécessaires à leur consultation.
- Sans réseau, afficher les détails disponibles et la date de dernière
  synchronisation.
- La carte interactive hors ligne n'est pas indispensable : afficher une
  interface sans carte. Une image préenregistrée reste une option, sous réserve
  des conditions d'utilisation du fournisseur.
- Un nouveau trajet ou une modification ne devient visible qu'après
  synchronisation.
- La première connexion et le premier téléchargement nécessitent du réseau.

Le choix du stockage local et la stratégie de conservation restent à définir.
Ne pas effacer de données encore nécessaires ou en attente de synchronisation.

## Photos, documents et demandes

Si leur création hors ligne est retenue, enregistrer les éléments localement
dans une file d'attente et les transmettre après reconnexion. Afficher leur état
et les éventuelles erreurs ; éviter les doublons lors des tentatives répétées.
Les conserver jusqu'à confirmation du serveur.

## Carte et données existantes

Le frontend et le mobile utilisent HERE Maps. La page de détail affiche la
polyline du trajet, les adresses de départ et d'arrivée et la durée. La carte
nécessite une connexion et une clé HERE configurée dans le projet mobile.

Les manœuvres ne sont pas actuellement demandées dans l'appel HERE existant :
leur récupération et leur stockage nécessiteraient une évolution spécifique.

## Sécurité et accès

- Utiliser un compte commun aux applications, identifié par un login et un
  mot de passe ; distinguer les rôles `DRIVER` et `OPERATOR`.
- Relier chaque compte `DRIVER` à un seul profil métier `driver`.
- Stocker uniquement le hash du mot de passe côté backend ; ne jamais renvoyer
  le mot de passe ou son hash au mobile.
- Délivrer un jeton après vérification du login et du mot de passe.
- Vérifier côté serveur l'accès aux seuls trajets et documents autorisés.
- Protéger les jetons et les données locales ; prévoir la gestion de session et
  la déconnexion.
- Ne pas embarquer de secret dans l'application.
- Configurer les origines CORS nécessaires sans considérer CORS comme une
  protection d'accès.

## Liste des itinéraires

- L'accueil affiche le prénom et le nom renvoyés à la connexion.
- L'API mobile renvoie uniquement les trajets affectés au chauffeur connecté,
  pour aujourd'hui et demain dans le fuseau Europe/Paris. Un trajet présent sur
  les deux journées apparaît dans les deux listes.
- La liste et le détail nécessitent actuellement le réseau. Le serveur ne
  renvoie le détail que si le trajet est affecté au chauffeur connecté.

## Demandes d'absence

- La page affiche les demandes du chauffeur et leur statut, sans soldes ni compteurs.
- Une demande est envoyée en ligne pour un type existant, avec des bornes incluses
  choisies en matin ou après-midi. La date de début ne peut pas être passée.
- Les demandes en attente ou validées ne peuvent pas se chevaucher. Un opérateur
  peut les accepter ou les refuser ; le chauffeur voit la décision et l'éventuel
  motif après actualisation. L'acceptation ne débite aucun compteur.
- Si l'envoi n'est pas confirmé, actualiser la liste avant de réessayer.

## Déclaration des frais

Le conducteur confirme ou décline les actions estimées et peut déclarer une
action pour une date non future, sans consulter de montant. L'historique est
accessible par mois. Le fonctionnement et le déploiement sont décrits dans
[Déclaration des frais](./declaration-frais.md).

## Ordre de réalisation suggéré

1. Tester le lancement du projet mobile sur un téléphone Android.
2. Mettre en place l'authentification et les autorisations chauffeur.
3. Afficher les trajets et leurs détails depuis le backend.
4. Ajouter la carte en ligne.
5. Implémenter et tester la consultation hors ligne.
6. Ajouter les photos, documents et demandes.

Tester tôt sur les téléphones réellement utilisés, notamment avec un réseau
faible ou absent.
