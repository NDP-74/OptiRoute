# Synchronisation Dashdoc : services et trajets

Pour une présentation métier du fonctionnement actuel, voir la [documentation fonctionnelle](./synchronisation-dashdoc-fonctionnelle.md).

> Le planning est alimenté par les webhooks Dashdoc. Le découpage récurrent à 20 h avec HERE reste disponible. Les exemples ci-dessous simulent une entrée Dashdoc avec les API OptiRoute existantes.

## 1. Modèle métier

- Un **service** représente la mission Dashdoc : client, chiffre d'affaires, identifiant/source externes et fenêtres horaires d'origine.
- Un **trajet (`Route`)** représente une portion opérationnelle calculée de cette mission. Un service peut avoir plusieurs trajets, notamment après découpage sur plusieurs journées.
- Le service conserve les **fenêtres sources**. Un trajet conserve ses propres horaires calculés, sa géométrie, ses kilomètres, sa durée, ses coûts et ses waypoints.
- Les fenêtres horaires ne sont pas des heures fixes de trajet : elles expriment les limites autorisées sur les opérations logistiques.

Les champs horaires actuellement nommés sur le service sont :

| Champ du service | Sens Dashdoc |
|---|---|
| `departureStart` / `departureEnd` | Début / fin du créneau du point de chargement (`origin.slots`) |
| `arrivalStart` / `arrivalEnd` | Début / fin du créneau du point de livraison (`destination.slots`) |

`Route` conserve ses heures calculées `departureStart` et `arrivalStart` et l'identifiant `segment_uid` du segment Dashdoc. L'ordre des segments et leurs créneaux proviennent du dernier payload webhook `DONE`, qui doit être conservé. Les bornes du service résument le premier et le dernier segment.

## 2. Données Dashdoc à importer

Dans l'exemple de réponse disponible, chaque élément de `deliveries[]` peut contenir :

- `origin.address` et `destination.address` avec nom, adresse et coordonnées ;
- `origin.slots[]` et `destination.slots[]` ;
- chaque slot contient `start` et `end` sous forme de date/heure ISO ;
- `uid` et/ou `remote_id` pour identifier la ressource externe.

Exemple de structure (les valeurs d'adresse et les dates de l'exemple ne sont pas des données de test métier) :

```json
{
  "uid": "dashdoc-service-uid",
  "remote_id": "reference-externe",
  "deliveries": [
    {
      "origin": {
        "address": {
          "name": "Entrepôt de chargement",
          "address": "10 rue de l'Entrepôt",
          "city": "Lyon",
          "latitude": 45.764,
          "longitude": 4.8357
        },
        "slots": [
          {
            "start": "2026-11-03T07:00:00+01:00",
            "end": "2026-11-03T09:00:00+01:00"
          }
        ]
      },
      "destination": {
        "address": {
          "name": "Site de livraison",
          "address": "20 avenue du Port",
          "city": "Paris",
          "latitude": 48.8566,
          "longitude": 2.3522
        },
        "slots": [
          {
            "start": "2026-11-03T15:00:00+01:00",
            "end": "2026-11-03T18:00:00+01:00"
          }
        ]
      }
    }
  ]
}
```

### Mapping et conservation des créneaux

1. Importer les dates ISO en conservant leur instant ; ne pas les réduire à une heure sans date.
2. Lire les origines et destinations dans `segments[]`, dans l'ordre `sort_order`. Le premier créneau `slots[]` de chaque site est prioritaire sur `scheduled_start_range` / `scheduled_end_range` du segment.
   Un créneau de **00:00 à 23:59 le même jour en Europe/Paris** représente une date sans heure : ses deux bornes sont neutralisées, sans reprendre les horaires de secours du segment. Sans heure de livraison, le chargement fournit la référence de départ ; sans heure de chargement, la livraison reste la cible. Le début réel du chargement est ignoré. Si ces créneaux sans heure ne permettent aucune référence, même via les segments voisins selon les règles existantes, l'événement entier est `IGNORED`, sans modification du service. L'absence complète de dates conserve son traitement en `FAILED`.
3. Viser le début du créneau de destination en mode **« Arriver à »**. Un dépassement de la fin du créneau ne génère pas d'avertissement dans le planning.
4. Chaque segment possède ses propres horaires et affectations. Le service résume seulement les bornes du premier et du dernier ; le payload d'origine reste disponible dans l'événement webhook.

L'identifiant externe doit permettre de retrouver le même objet à chaque synchronisation. Choisir un identifiant Dashdoc stable (`uid` ou identifiant équivalent confirmé sur l'API réellement utilisée) et le combiner avec `externalSource = DASHDOC`. Une référence `remote_id` peut être conservée comme référence métier si elle est distincte.

## 3. Règles d'import du service et des trajets

### 3.1 Création et mise à jour sans doublon

Comportement cible pour chaque message ou import Dashdoc :

1. Normaliser le payload Dashdoc vers les données internes de service, points logistiques, fenêtres et affectation.
2. Rechercher le service par la clé externe `(externalSource, externalId)`.
3. Si absent, créer le service et ses trajets.
4. Si présent, mettre à jour ce service et réconcilier ses trajets, sans créer de doublons lors d'une livraison répétée du même message.
5. Effectuer l'écriture du service et de ses trajets comme une unité cohérente. En cas d'échec du calcul ou de sauvegarde d'un trajet, ne pas laisser apparaître une mission partiellement synchronisée comme valide.

Dashdoc fait autorité sur les champs qu'il fournit. Les données propres à OptiRoute sont conservées, sauf lorsqu'un segment est supprimé dans Dashdoc : tous ses trajets, étapes et événements internes sont alors supprimés dans OptiRoute. Les autres segments du service sont conservés. Les anciens trajets Dashdoc sans identifiant de segment doivent être supprimés avant leur nouvelle synchronisation.

Les webhooks `transport.updated` créent ou mettent à jour le service ; `transport.deleted` le supprime. Chaque segment est réconcilié par son `uid`.

Pour un `transport.updated`, si au moins un segment n'a pas de conducteur ou si son conducteur ne correspond à aucun conducteur OptiRoute, le service entier est supprimé avec ses trajets et événements internes. S'il n'existe pas, aucune création n'a lieu. Dans les deux cas, le webhook est `DONE` et les liaisons à vide sont réconciliées. Une correspondance conducteur ambiguë ne provoque pas de suppression : le webhook reste `IGNORED`.

### 3.2 Durées de manutention

Chaque route conserve :

- `loadingDuration` ;
- `unloadingDuration`.

Pour l'ensemble du service Dashdoc, le premier trajet porte le chargement du type de sa semi-remorque et le dernier trajet le déchargement du type de la sienne ; tous les autres trajets portent 0/0. Si le service ne comporte qu'un trajet, il porte les deux durées. Cela s'applique aussi aux portions issues d'un découpage multijour. Les durées sont modifiables depuis le formulaire d'une semi-remorque et sont communes à toutes celles de ce type. Les types existants et nouveaux commencent à **30 minutes pour chaque opération**. Une semi-remorque ou un type absent rend l'événement `IGNORED` sans modifier le service.

À chaque synchronisation, cette répartition remplace les durées des trajets, y compris les valeurs modifiées manuellement dans l'onglet du trajet ; elle est réévaluée si les segments changent ou sont réordonnés. Modifier un type ne déclenche pas de synchronisation : les durées prennent effet au prochain webhook du transport. Les événements déjà terminés ne sont pas retraités automatiquement.

Une durée s'applique à l'opération réelle de chargement ou de déchargement. Un point d'arrêt nocturne ne constitue pas un nouveau chargement/déchargement et ne duplique pas la durée. Si le conducteur est déjà chargé, le chargement restant à effectuer vaut zéro.

### 3.3 Calcul des horaires de trajet

Les horaires calculés d'un trajet sont :

- `departureStart` : heure de départ ;
- `arrivalStart` : heure d'arrivée.

Pour chaque segment Dashdoc, viser l'arrivée minimale. À défaut, partir à sa date de départ ; sinon viser le départ du segment suivant, puis partir à l'arrivée du segment précédent. Sans aucune de ces références, l'événement passe immédiatement en `FAILED`.

À une origine de catégorie `loading`, la disponibilité est le début du créneau prévu, plus la durée de chargement. Si le départ calculé est antérieur, décaler les horaires des portions sans recalcul GPS. Le début réel `real_start` et la fin réelle `real_end` ne sont pas utilisés. Les dépassements de créneau ou de plage habituelle, les chevauchements et les ruptures géographiques entre portions ne génèrent pas d'avertissement sur les trajets.

Pour une création manuelle, seule l'heure de recherche et le calcul de durée déterminent les horaires du trajet. Pour Dashdoc, la synchronisation doit distinguer les fenêtres sources enregistrées sur le service des horaires effectivement calculés pour chacun des trajets.

Les heures calculées doivent utiliser le fuseau métier `Europe/Paris` pour les règles locales, notamment la coupure de 20 h. Les dates sources Dashdoc restent des instants ISO non ambigus.

### 3.4 Découpage sur plusieurs jours

La synchronisation doit pouvoir produire **plusieurs trajets rattachés au même service**. Appliquer les règles récursivement, quel que soit le nombre de journées.

- Si un déplacement doit continuer après 20 h, couper à la position estimée du camion à **20 h**.
- Pour un grand routier (`LONG_HAUL`), estimer cette position à partir du temps de parcours cumulé sur le tracé ; ne pas utiliser une simple proportion des kilomètres. Il s'agit d'une position théorique, sans recherche d'aire de stationnement.
- Pour un grand régional (`SHORT_DISTANCE`), utiliser le stationnement si sa distance minimale à vol d'oiseau aux segments du tracé est strictement inférieure à 50 km et si l'arrivée reste dans la fenêtre le lendemain en repartant à partir de 5 h. Le trajet vers le stationnement est limité à 10 h de conduite ; au-delà, ou si la fenêtre de livraison ouvre après le lendemain 20 h, le stationnement n’est pas retenu pour cette nuit. Le déchargement commence après l'arrivée ; sa durée n'est pas retranchée aux horaires d'arrivée. La proximité est calculée localement sur la géométrie HERE, puis deux calculs routiers vérifient le détour réel et les horaires. Sinon, appliquer la coupure sur route à 20 h ; l'exception de reprise avant 5 h reste possible uniquement dans ce mode Grand routier.
- Pour un régional (`REGIONAL`), si la livraison est prévue le lendemain du départ, créer obligatoirement origine → stationnement puis stationnement → livraison, même si le trajet direct pourrait être terminé le jour du départ.
- Pour les trajets de retour au stationnement retenus par ces règles, aucune heure obligatoire d'arrivée n'est imposée : le retour peut dépasser 20 h.
- La coupure à 20 h ne crée pas une livraison ni un déchargement.
- Les temps de pause ne sont pas inclus dans ce calcul ; ils sont gérés séparément.

Pour la reprise, viser par défaut l'arrivée minimale `arrivalStart`. L'arrivée calculée est l'heure d'arrivée effective du camion ; le déchargement commence ensuite et ne décale pas cette heure. Si viser l'arrivée minimale impose un départ avant 05 h, essayer un départ à 05 h et une arrivée plus tardive dans la fenêtre. Si la borne maximale ne le permet pas, reprendre exceptionnellement avant 05 h en visant la borne maximale, au plus tôt à minuit le lendemain de la coupure. Le grand régional n'utilise son stationnement que si l'arrivée reste dans sa fenêtre avec une reprise à partir de 05 h ; sinon, ses règles de coupure sur route restent applicables.

Sans arrivée minimale, conserver la borne maximale comme cible. Sans échéance, reprise à 05 h. Le chargement n'est jamais déduit une seconde fois après une nuit. Le mode Manuel, sans fenêtres sources, conserve l'heure et le mode choisis dans le formulaire.

Les origines/destinations successives doivent se rejoindre exactement. Les détours vers le stationnement sont de vrais tronçons routiers et contribuent aux distances et coûts.

### 3.5 Coûts et chiffre d'affaires

- Calculer normalement les coûts de chaque trajet à partir de sa distance, sa durée, ses péages/carburant et des règles de coûts existantes.
- Ne pas ajouter de coût spécial uniquement parce que la mission est découpée.
- Répartir le chiffre d'affaires du service au prorata des kilomètres de chaque trajet :

```text
CA trajet i = CA du service × distance du trajet i
                             / somme des distances de tous les trajets
```

- Après arrondi, garantir que la somme des CA des trajets égale exactement le CA du service.
- Ne jamais répéter la totalité du CA sur chaque trajet.
- Les liaisons à vide automatiques sont des services distincts à CA nul : elles ne participent pas à la répartition du CA des services chargés.

### 3.6 Liaisons à vide automatiques

Après le traitement de la file Dashdoc, un traitement indépendant réconcilie les liaisons entre trajets en charge consécutifs, pour le **même conducteur et le même tracteur**. Le fuseau de la journée est `Europe/Paris`. Une portion intermédiaire d'un segment multijour n'est pas considérée comme un chargement ou une livraison : aucun vide ne remplace la liaison déjà effectuée en charge.

**Dans une même journée :**

- Origine : livraison du trajet précédent. Destination : chargement du suivant. Si les coordonnées sont identiques, aucun trajet à vide.
- Pour deux services **Dashdoc** consécutifs du même chauffeur et tracteur sur la même journée, faire partir la liaison à vide dès la fin du déchargement du premier. Le second trajet ne peut partir avant l'arrivée à vide plus sa durée de chargement : si nécessaire, décaler ses horaires et événements sans nouveau GPS ; sinon conserver son départ prévu. Les conflits suivants sont réconciliés à leur tour. Si le décalage nécessite plusieurs journées, signaler `FAILED` sans appliquer la correction. En cas de chevauchement, conserver en priorité le trajet dont l'arrivée est la plus tôt ; à égalité, le choix est stable par identifiant. Cette correction peut aussi relier deux segments du même service. Les trajets manuels ne sont pas décalés automatiquement.
- Lorsqu'un nouvel import restaure temporairement les horaires d'origine d'un trajet chargé déjà décalé, sa liaison est remise en attente même si le contenu Dashdoc est identique. La réconciliation réapplique si nécessaire le décalage, sans recalcul GPS lorsque les coordonnées n'ont pas changé.
- Pour les autres liaisons, la cible de calcul est le début du créneau prévu du segment suivant dans le dernier webhook `DONE`, ou le début de chargement enregistré pour un service manuel. Sans cette heure exploitable, signaler un conflit.
- Pour ces autres liaisons, calculer une arrivée à cette cible, puis vérifier la disponibilité : **arrivée précédente + durée de déchargement de la route précédente**.
- Si nécessaire, décaler le départ à cette disponibilité, **sans refaire le calcul GPS**. L'arrivée suit avec la même durée, sans avertissement en cas de dépassement du créneau de chargement. Le trajet chargé suivant n'est pas décalé automatiquement.
- Le trajet est créé dans un **service à vide séparé**, nommé « nom du lieu de départ - nom du lieu d'arrivée », avec un CA nul, sans chargement/déchargement propre. Ses coûts sont calculés normalement et ne sont pas répartis sur les services chargés. Sa semi-remorque est celle du trajet suivant. Les services existants sont renommés lors d'une prochaine mise à jour de leur liaison, pas simplement lors du déploiement.
- Une nouvelle version des horaires ou affectations actualise la liaison existante sans nouveau GPS. Seul un changement de coordonnées recalcule son itinéraire, en conservant son mode GPS. L'association repose sur les services/segments, pas uniquement sur les identifiants des portions : un nouveau découpage ne crée pas de doublon.
- Ne pas créer de doublon lorsqu'un trajet à vide existe déjà sur l'intervalle pour le conducteur ou le tracteur ; signaler le conflit. Les trajets manuels ne sont jamais modifiés.
- Une liaison automatique devenue inutile est supprimée si elle ne contient aucune étape ni aucun événement interne. Sinon elle est conservée et signalée. De même, un changement de lieux d'une liaison enrichie nécessite une intervention manuelle ; ses étapes/événements ne sont pas écrasés.
- Un trajet chargé décalé par une liaison Dashdoc terminée affiche une information dans le planning et son détail, sans avertissement. Les conflits explicitement liés au chevauchement et les anciens messages persistés de retard ou de décalage sont masqués sur les trajets, mais restent disponibles pour le diagnostic en Administration. Les autres anomalies d'une liaison générée apparaissent sur le trajet à vide ; sans vide généré, elles restent visibles sur les trajets en charge concernés. L'Administration expose les liaisons, leurs statuts, tentatives et erreurs via `GET /api/dashdoc/empty-trips?page=0` ; les paramètres `status` (`PENDING`, `DONE`, `FAILED`) et `sort` (`ID_DESC`, `ID_ASC`, `ROUTES`, `STATUS`) filtrent et trient avant pagination. Le tri par ancienneté utilise l'identifiant de création, et non une date de modification.

**Entre deux journées planifiées**, même séparées par des jours sans trajet :

- La liaison part au plus tôt après la livraison et le déchargement du dernier trajet, et vise le début du créneau de chargement du trajet suivant.
- Un grand routier rejoint directement le chargement suivant. Le même planificateur que pour les trajets en charge répartit le parcours sur les journées : coupure à l'heure de fin configurée ou arrêt avant la destination selon les règles multijours.
- Un régional rejoint son stationnement après le dernier déchargement, puis repart du stationnement pour le premier chargement. Si l'arrivée minimale impose un départ avant l'heure de début de journée, ce départ est repoussé à cette heure lorsque l'arrivée reste possible dans les limites ci-dessous ; sinon il part plus tôt.
- Lorsque le trajet suivant reprend un segment Dashdoc depuis une coupure (`breaking`), sans nouveau chargement, la liaison inter-journées vise son départ prévu plutôt qu'un créneau de chargement inexistant. Cela permet notamment la reprise d'un service par un autre conducteur.
- Si Dashdoc ne fournit qu'une date de chargement sans heure précise, la liaison inter-journées vise le départ calculé du trajet chargé diminué de sa durée de chargement. Un horaire de chargement totalement absent reste signalé comme conflit.
- Un grand régional suit la règle régionale si la distance à vol d'oiseau entre la dernière livraison et son stationnement est inférieure ou égale au seuil configuré ; au-delà, il suit la règle du grand routier. Un stationnement requis mais non renseigné est signalé en `FAILED`.
- L'arrivée à vide ne dépasse ni la fin de la fenêtre de chargement ni le départ prévu du trajet chargé diminué de sa durée de chargement. Si nécessaire, le vide part plus tôt ; le trajet chargé n'est pas décalé. Si la contrainte est impossible, elle est signalée en `FAILED`.
- Si toute la fenêtre de chargement enregistrée se situe avant le jour du départ chargé suivant, la liaison vise à la place ce départ moins la durée de chargement, le jour du départ. Le créneau précédent n'est alors pas respecté. Si le chargement calculé doit commencer avant minuit, la liaison est signalée en `FAILED`.
- Si la fenêtre commence la veille mais se poursuit le jour du départ chargé, seule sa partie à partir de minuit est utilisée pour la liaison.
- Les portions d'une liaison inter-journées appartiennent à un même service à vide, sans manutention ni chiffre d'affaires. Les coordonnées identiques ne produisent pas de portion inutile ; un régional peut néanmoins avoir un aller-retour au stationnement lorsque les deux lieux chargés sont identiques. Les changements de trajets, de conducteur ou de paramètres sont pris en compte à la prochaine réconciliation. Une replanification recalcule les portions ; si elles contiennent des étapes ou événements, elles sont conservées et signalées plutôt qu'écrasées.

**Suivi et déploiement :** appliquer d'abord `backend/src/main/resources/db/manual/2026-12-16-add-empty-trip-links.sql`. Les deux nouvelles tables sont techniques : `empty_trip_link` associe les trajets et le service à vide, `empty_trip_refresh` conserve la demande de réconciliation même après redémarrage. Aucun champ Dashdoc supplémentaire n'est ajouté à `route`. Les identifiants sources sont conservés sans suppression en cascade afin de pouvoir signaler une liaison enrichie dont un trajet chargé a été supprimé.

Pour les corrections de chevauchement, appliquer aussi `backend/src/main/resources/db/manual/2026-12-22-empty-trip-overlaps.sql` avant le nouveau backend. La liaison mémorise `resolves_overlap` et `overlap_shift_seconds` : le décalage est soustrait pour comparer les horaires initiaux, restauré avant une nouvelle synchronisation du trajet concerné ou lorsque la liaison disparaît, puis recalculé. Un rejeu ne cumule donc pas les décalages. Aucun nouvel itinéraire à vide n'est créé si la liaison existe déjà ; sans déplacement géographique, le décalage tient compte du déchargement précédent et du chargement suivant. Les horaires sources Dashdoc restent inchangés.

Chaque import/suppression réussi demande une réconciliation dans sa transaction. Après la file chargée, les liaisons `PENDING` éligibles sont traitées dans leurs propres transactions : une erreur GPS n'annule jamais l'import chargé. Si un passage atteint sa limite de 50 webhooks, les vides attendent le passage suivant pour laisser la priorité aux imports restants. Une erreur est retentée après cinq minutes, jusqu'à six échecs au total, puis `FAILED`. Une entrée inchangée en échec ne repart pas à zéro à chaque webhook ; un changement des données de la liaison la remet en attente. Les conflits métier ne bouclent pas : ils sont réexaminés lors du prochain import réussi. Les erreurs de réconciliation sont visibles en Administration et retentées après cinq minutes.

Les conflits métier sont également affichés en `FAILED`, avec leur motif dans l'avertissement : contrairement aux échecs techniques épuisés, ils sont réexaminés à la prochaine réconciliation. Pour une base existante, appliquer `backend/src/main/resources/db/manual/2026-12-16-merge-empty-trip-conflicts.sql` avant de déployer le backend : ce script convertit les anciens statuts `CONFLICT` et adapte la contrainte SQL.

La pause de synchronisation définie dans les paramètres de planification suspend également ce traitement. Un verrou transactionnel commun évite que plusieurs instances Railway importent des trajets chargés et réconcilient des vides simultanément. La réconciliation examine les trajets enregistrés ; elle n'est pas déclenchée par une simple consultation. Le bouton **Actualiser les trajets à vide** dans les paramètres de planification demande une réconciliation globale en arrière-plan sans enregistrer les changements non sauvegardés du formulaire ; en pause, la demande attend la reprise. Après déploiement, le premier webhook traité avec succès déclenche également une réconciliation ; les anciens webhooks ne sont pas rejoués.

Pour limiter les lectures et calculs répétés, les portions d'un segment sont indexées pendant chaque réconciliation et les conflits avec les trajets à vide sont recherchés directement en base. Les résultats GPS identiques sont réutilisés uniquement pendant une même planification, jamais entre deux traitements.

## 4. API OptiRoute disponible pour tester

Le modal de création/modification permet la saisie manuelle du départ, de l'arrivée, des points de passage et d'une heure de départ ou d'arrivée. Il ne permet pas de renseigner les fenêtres horaires Dashdoc ; celles-ci sont fournies par les webhooks. En modification, un changement de départ, d'arrivée ou de l'état « trajet à vide » nécessite un nouveau calcul ; un retour à la valeur calculée de « trajet à vide » annule cette nécessité. L'ajout d'une étape vide ne nécessite pas de calcul. Le service n'est replanifié que si un nouveau calcul est effectivement demandé.

Les API métiers nécessitent un jeton Bearer. Authentification via `POST /api/auth/login`, avec un compte existant. Les identifiants conducteur et tracteur du payload doivent correspondre à des enregistrements existants (`GET /api/drivers` et `GET /api/tractors`).

La page Administration permet de consulter les événements webhook, leur payload et leur dernière erreur, par pages de 20 événements (les plus récents d'abord). L'API `GET /api/dashdoc/webhook-events?page=0` accepte aussi les filtres `transport` (recherche partielle), `status`, `from` / `to` (dates `yyyy-MM-dd`, fuseau Europe/Paris) et `sort` (`EVENT_DESC`, `EVENT_ASC`, `TRANSPORT`, `STATUS`). Elle utilise la même authentification Bearer que les autres API métiers. L'application ne gère actuellement pas de rôles : tous les comptes authentifiés peuvent accéder à ces données.

**Tentatives et pause :** un événement en échec reste `PENDING` et est rejoué toutes les 5 minutes. Après 5 nouvelles tentatives (6 échecs au total), il passe en `FAILED` et n'est plus rejoué ; il ne bloque plus les événements suivants du même transport. La page **Planification > Paramètre** permet d'activer ou de suspendre le traitement des webhooks et des liaisons à vide. L'état est enregistré dans `planning_settings` et partagé entre instances ; le changement s'applique après enregistrement, sans redémarrage, entre deux opérations. Une opération déjà en cours se termine. La réception des webhooks continue pendant la pause et les événements éligibles reprennent automatiquement à la réactivation. La page Administration affiche l'état enregistré en lecture seule (`GET /api/dashdoc/webhook-queue`).

**Migration de la pause :** avant de déployer le backend, appliquer `backend/src/main/resources/db/manual/2026-12-16-add-dashdoc-pause-setting.sql`. La synchronisation est active par défaut (`dashdoc_webhook_paused = false`). Si l'ancienne variable Railway `DASHDOC_WEBHOOK_PAUSED` est à `true` et que la pause doit être conservée au déploiement, exécuter après la migration et avant le déploiement : `UPDATE planning_settings SET dashdoc_webhook_paused = true WHERE id = 1;`. La variable Railway n'est plus lue et peut ensuite être supprimée. Le script ne la lit pas automatiquement ; ne pas relancer un ancien backend utilisant encore cette variable en parallèle avec le nouveau pour piloter la même file.

### 4.1 Obtenir un jeton (PowerShell)

Remplacer l'adresse et le mot de passe par ceux d'un compte de développement autorisé :

```powershell
$baseUrl = "http://localhost:8080"
$loginBody = @{
    email = "COMPTE_DE_TEST"
    password = "MOT_DE_PASSE_DE_TEST"
} | ConvertTo-Json

$login = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/api/auth/login" `
    -ContentType "application/json" `
    -Body $loginBody

$headers = @{ Authorization = [string]::Concat('Bearer', ' ', $login.token) }
```

### 4.2 (Optionnel) Vérifier le calcul seul

`POST /api/routes/calculate` calcule et retourne des propositions d'itinéraire sans créer de service. Utiliser l'heure minimale de livraison comme `routeTime` et `timeMode: ARRIVAL`.

```powershell
$routeBody = @'
{
  "origin": {
    "name": "Entrepôt de chargement",
    "address": "10 rue de l'Entrepôt, Lyon",
    "lat": 45.7640,
    "lng": 4.8357
  },
  "destination": {
    "name": "Site de livraison",
    "address": "20 avenue du Port, Paris",
    "lat": 48.8566,
    "lng": 2.3522
  },
  "waypoints": [],
  "mode": "FASTEST",
  "routeTime": "2026-11-03T15:00:00+01:00",
  "timeMode": "ARRIVAL",
  "driverId": 1,
  "tractorId": 1,
  "emptyTrip": false
}
'@

$routes = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/api/routes/calculate" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body $routeBody

$routes.routes
```

Remplacer les coordonnées et les IDs par des données de test cohérentes. `waypoints` est une liste ordonnée de `{ "name", "address", "lat", "lng" }`. La réponse contient notamment `duration`, `distanceMeters`, `polyline`, `type` et les coûts.

### 4.3 Créer un service et un trajet Dashdoc simulés

`POST /api/transports` calcule l'itinéraire puis planifie la mission. Pour `REGIONAL`, une mission nécessitant une nuit passe par le stationnement. Pour `SHORT_DISTANCE`, ce choix dépend des deux conditions ci-dessus. Les autres cas suivent la coupure à 20 h estimée par HERE. Ce POST manuel n'exerce pas la réconciliation des webhooks et ne fournit pas leurs valeurs par défaut.

Le corps ci-dessous illustre le contrat de création manuelle. Il reprend des fenêtres comparables à Dashdoc et fournit explicitement les deux durées, car les valeurs par défaut de l'import webhook ne s'appliquent pas à ce POST :

```powershell
$transportBody = @'
{
  "name": "Test Dashdoc - Lyon vers Paris",
  "externalId": "dashdoc-test-uid-20261103-001",
  "externalSource": "DASHDOC",
  "driverId": 1,
  "tractorId": 1,
  "semiTrailerId": null,
  "emptyTrip": false,
  "routeTime": "2026-11-03T15:00:00+01:00",
  "timeMode": "ARRIVAL",
  "originName": "Entrepôt de chargement",
  "originAddress": "10 rue de l'Entrepôt, Lyon",
  "originLat": 45.7640,
  "originLng": 4.8357,
  "destinationName": "Site de livraison",
  "destinationAddress": "20 avenue du Port, Paris",
  "destinationLat": 48.8566,
  "destinationLng": 2.3522,
  "revenue": 850.00,
  "serviceTiming": {
    "loadingDurationMinutes": 45,
    "unloadingDurationMinutes": 45,
    "departureStart": "2026-11-03T07:00:00+01:00",
    "departureEnd": "2026-11-03T09:00:00+01:00",
    "arrivalStart": "2026-11-03T15:00:00+01:00",
    "arrivalEnd": "2026-11-03T18:00:00+01:00"
  },
  "waypoints": []
}
'@

$created = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/api/transports" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body $transportBody

$created
```

Ici, `serviceTiming.departure*` représente le créneau du chargement et `serviceTiming.arrival*` celui de la livraison. Le backend utilise `serviceTiming.arrivalStart` comme heure de calcul en mode « Arriver à ».

> **Important :** ce test crée réellement des données. Utiliser un environnement de développement et un `externalId` de test inédit. Répéter le POST ne vérifie pas l'idempotence : l'API actuelle créera un autre service.

### 4.4 Vérifier les données enregistrées

Lire le détail avec l'ID renvoyé par la création :

```powershell
$serviceId = $created.id

Invoke-RestMethod `
    -Method Get `
    -Uri "$baseUrl/api/transports/$serviceId" `
    -Headers $headers
```

Vérifier dans la réponse :

- `serviceTiming.loadingDurationMinutes` et `unloadingDurationMinutes` ;
- les quatre bornes sources de `serviceTiming` ;
- `departureStart` et `arrivalStart` du trajet ;
- `waypoints`, la distance, la durée et les coûts.

Le planning se vérifie également avec :

```powershell
Invoke-RestMethod `
    -Method Get `
    -Uri "$baseUrl/api/transports/planning?startDate=2026-11-03&endDate=2026-11-05" `
    -Headers $headers
```

`endDate` est une borne exclusive dans le service de planning. Les dates minimales des trajets déterminent le jour affiché.

### 4.5 Tester un Grand routier avec coupure à 20 h (HERE)

Configurer `routing.provider=here` et une clé HERE valide. Réutiliser `$baseUrl` et `$headers` de la section 4.1. Remplacer `driverId` par un conducteur existant de type `LONG_HAUL`, ainsi que les identifiants de véhicule. La date de livraison doit être le lendemain de celle du chargement en `Europe/Paris`.

```powershell
$longHaulBody = @'
{
  "name": "Test Grand routier - Lille vers Nice",
  "externalId": "dashdoc-test-long-haul-20261103-001",
  "externalSource": "DASHDOC",
  "driverId": 1,
  "tractorId": 1,
  "emptyTrip": false,
  "routeTime": "2026-11-03T16:00:00+01:00",
  "timeMode": "DEPARTURE",
  "originName": "Lille",
  "originLat": 50.6292,
  "originLng": 3.0573,
  "destinationName": "Nice",
  "destinationLat": 43.7102,
  "destinationLng": 7.2620,
  "revenue": 1500.00,
  "serviceTiming": {
    "loadingDurationMinutes": 45,
    "unloadingDurationMinutes": 45,
    "departureStart": "2026-11-03T16:00:00+01:00",
    "departureEnd": "2026-11-03T18:00:00+01:00",
    "arrivalStart": "2026-11-04T13:00:00+01:00",
    "arrivalEnd": "2026-11-04T16:00:00+01:00"
  },
  "waypoints": []
}
'@

$created = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/api/transports" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body $longHaulBody

$detail = Invoke-RestMethod `
    -Method Get `
    -Uri "$baseUrl/api/transports/$($created.id)" `
    -Headers $headers

$detail.routes
```

Le calcul de progression part ici à 16 h 45, après chargement. Les horaires réels dépendent de la réponse HERE ; ce payload n'est pas un résultat de routage garanti.

Vérifier :

1. Un service, deux trajets : le premier arrive le 3 novembre à `20:00:00+01:00`, le second part le 4 novembre.
2. Destination du premier et origine du second ont les mêmes coordonnées.
3. Le second arrive à 15 h 15, avant les 45 minutes de déchargement. Son départ vaut 15 h 15 moins sa durée routière, sans nouveau chargement.
4. Les waypoints ajoutés au test apparaissent sur la portion correspondante, dans l'ordre initial.
5. Chaque portion possède sa géométrie, sa durée, sa distance et ses coûts. Le CA est réparti par distance, sans duplication.
6. La création depuis un itinéraire (`POST /api/transports/from-route`) et sa modification (`PUT /api/transports/{id}/from-route`) appliquent la même règle.

Cas limites :

- Trajet achevé avant 20 h ou exactement à 20 h : pas de portion fictive. Départ demandé à partir de 20 h : report au lendemain à 5 h.
- Livraison à J+2 et au-delà : répéter la coupure chaque soir à 20 h si nécessaire. Sans `serviceTiming`, un trajet de 10 h partant à 15 h est découpé en 15 h–20 h puis 5 h–10 h.
- Avec une livraison à 12 h le lendemain, ce même trajet reprend à 7 h ; avec une livraison à 9 h, il reprend exceptionnellement à 4 h. Le chargement est supposé terminé à 15 h dans ces exemples.
- Départ calculé du deuxième trajet sur la veille : HTTP `422`, code `TRANSPORT_PLANNING_ERROR`, et aucune sauvegarde partielle.
- Le recalcul du premier trajet exige un départ avant la fin du chargement : même erreur de planning, pas de décalage silencieux.
- `routing.provider=ptv` pour un cas nécessitant la chronologie : HTTP `422` indiquant que HERE est requis.
- Durée de chargement/déchargement absente : zéro pour le calcul manuel, sans appliquer automatiquement les 30 minutes de l'import Dashdoc.

Le point à 20 h reste une estimation théorique sur la route, sans validation d'un stationnement réel. Le découpage répète les nuits à l'arrêt ; il n'ajoute pas les pauses réglementaires.

Tests automatisés ciblés, sans requête réelle au fournisseur ni base de données :

```powershell
Set-Location backend
.\mvnw.cmd "-Dtest=HereApiClientTest,RouteHereParserTest,RoutingServiceTest,FlexiblePolylineDecoderTest,RouteGeometryTest,RouteTimelineTest,TransportRoutePlannerTest,TransportFacadeServiceTest,ServiceRouteServiceTest,GlobalExceptionHandlerTest" test
```

### 4.6 Tester le Grand régional et le choix du stationnement

Réutiliser le payload `$longHaulBody` de la section 4.5 avec un conducteur existant de type `SHORT_DISTANCE`, possédant un stationnement à proximité du tracé Lille–Nice. Choisir les coordonnées à partir du tracé retourné par `POST /api/routes/calculate`, pas de la ligne droite Lille–Nice.

```powershell
$shortDistance = $longHaulBody | ConvertFrom-Json
$shortDistance.driverId = 2 # Remplacer par l'ID du Grand regional de test.
$shortDistance.name = "Test Grand regional - stationnement"
$shortDistance.externalId = "dashdoc-test-short-distance-20261103-001"

$created = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/api/transports" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body ($shortDistance | ConvertTo-Json -Depth 10)

$detail = Invoke-RestMethod `
    -Method Get `
    -Uri "$baseUrl/api/transports/$($created.id)" `
    -Headers $headers

$detail.routes
```

Le conducteur et son stationnement doivent être configurés via les écrans/API existants avant ce test. Chaque POST crée un nouveau service ; utiliser des identifiants externes de test distincts.

Vérifications :

| Cas | Résultat attendu |
|---|---|
| Stationnement à moins de 50 km et livraison faisable le lendemain à partir de 5 h | Destination du premier trajet et origine du second = stationnement ; départ du second à partir de 5 h |
| Reprise calculée à 5 h exactement | Stationnement accepté |
| Stationnement à 50 km exactement ou au-delà | Coupure sur route à 20 h |
| Proche à vol d'oiseau, mais détour routier imposant une reprise avant 5 h | Stationnement refusé, règle Grand routier conservée |
| Retour au stationnement trop long pour permettre la reprise calculée | Stationnement refusé, pas de chevauchement entre portions |
| Coordonnées de stationnement absentes | Règle Grand routier |
| Livraison sur plusieurs journées | Décision réévaluée à chaque nuit ; stationnement retenu seulement si la livraison devient réalisable le lendemain |

Le retour au stationnement retenu peut dépasser 20 h. Les waypoints sont répartis selon la projection du stationnement sur le tracé et restent ordonnés ; les coûts et le CA portent uniquement sur les trajets finalement enregistrés. Pour les seuils précis, les tests automatisés contrôlent 49 999 m, 50 000 m et 50 001 m sans dépendre d'une réponse HERE réelle.

## 5. Vérifications de la synchronisation

1. Un `updated` crée le service absent et un ou plusieurs trajets par segment, avec leurs affectations propres et sans doublon au rejeu.
2. Un segment sans conducteur ou avec un conducteur inconnu dans OptiRoute supprime le service entier et rend le webhook `DONE`. Une correspondance conducteur ambiguë, un tracteur non reconnu ou une semi-remorque ou un type absent rend l'événement `IGNORED` sans modifier le service. Une suppression Dashdoc supprime le service.
3. L'arrivée minimale est la cible GPS ; après chargement, le départ et l'arrivée sont décalés ensemble. Un dépassement de la borne maximale apparaît en rouge dans le planning.
4. Les changements d'horaire ne recalculent pas l'itinéraire ; un changement de coordonnées recalcule seulement le segment concerné, en utilisant le mode rapide ou économique enregistré. La création utilise le mode rapide.
5. Si un segment n'a aucune date de référence utilisable, l'événement est immédiatement `FAILED`. Les erreurs temporaires sont retentées ; aucune synchronisation partielle n'est enregistrée.

## 6. Comportement de la synchronisation réelle

- Configurer `DASHDOC_WEBHOOK_AUTHORIZATION` avec la valeur complète du header `Authorization`, exposer `POST /api/dashdoc/webhook` en HTTPS et souscrire à `updated` et `deleted`. Sans cette configuration, l'endpoint répond 503.
- La [documentation Dashdoc v4](https://developer.dashdoc.com/docs/webhooks/webhooks-v2) indique que `data` reflète le transport au moment de la création du webhook, sous réserve des droits de visibilité de la connexion ; `created` permet d'ordonner les versions. Les changements d'état et de suivi (`assigned`, `on_loading_site`, `loading_complete`, etc.) possèdent leurs propres événements : l'abonnement actuel à `updated` et `deleted` ne garantit donc pas leur réception immédiate.
- Appliquer les scripts `backend/src/main/resources/db/manual/2026-12-02-add-dashdoc-webhook-events.sql` et `backend/src/main/resources/db/manual/2026-12-14-add-dashdoc-segment-route.sql`. Ce dernier migre les identifiants de l'ancienne colonne puis supprime les champs Dashdoc précédemment ajoutés à `route`. Supprimer préalablement les anciens services Dashdoc sans association de segment. Une réponse 202 confirme l'enregistrement de l'événement, pas la fin du calcul.
- Les événements `PENDING` sont traités dans l'ordre par transport ; un échec temporaire est retenté toutes les cinq minutes, jusqu'à cinq nouvelles tentatives, puis passe en `FAILED`. Une suppression plus récente peut dépasser un événement bloqué. Un `transport.updated` sans conducteur associé à un segment ou avec un conducteur inconnu supprime le service et passe en `DONE`. Un événement est notamment `IGNORED` si la correspondance conducteur est ambiguë, si le tracteur est absent ou non reconnu, si la semi-remorque ou son type est absent, ou s'il est remplacé par un événement plus récent. Le motif est consultable dans son détail. Les événements `DONE`, `IGNORED` et `FAILED` ne sont pas retentés.
- Chaque conducteur est associé par `trucker.display_name` au prénom et nom OptiRoute normalisés ; chaque véhicule par `vehicle.license_plate`. Une semi-remorque avec type est obligatoire pour chaque segment ; une plaque inconnue ou ambiguë provoque une erreur retentée.
- Le service est identifié par `data.uid`, son nom vient de `deliveries[0].shipper_address.name`, à défaut de `shipper_address.company.name`, puis des adresses du premier segment ; son chiffre d'affaires vient de `pricing_total_price` si présent. Les durées proviennent des types de semi-remorques.
- Avant de supprimer la table `customer`, arrêter le backend puis appliquer le script manuel `backend/src/main/resources/db/manual/2026-12-22-remove-customer-links.sql` et déployer la nouvelle version. Le script retire les colonnes de liaison et adapte les signatures des liaisons à vide ; les noms des services existants sont conservés.
- Lorsqu'un segment est supprimé dans Dashdoc, tous ses trajets OptiRoute sont supprimés avec leurs étapes et événements internes, sans bloquer la synchronisation ni supprimer les autres segments du service. Un recalcul d'un segment conservé préserve les étapes, les événements et leur mode GPS. Si les portions du segment ont des modes ou états à vide différents, le recalcul est refusé pour éviter un choix arbitraire.
- Ne pas purger le dernier événement `DONE` d'un transport encore synchronisé : son payload est nécessaire pour retrouver l'ordre, les créneaux et les références d'horaires, sans colonnes supplémentaires sur les trajets.
- Un ancien événement `DONE` contenant uniquement des dates sans heure précise reste lisible pour conserver les trajets déjà enregistrés ; une nouvelle référence prévue précise permet ensuite de les réactualiser. Les nouveaux événements sans référence horaire exploitable restent `IGNORED`.
- Le planning ouvert ne se rafraîchit pas automatiquement après un webhook. Les pauses réglementaires ne sont pas calculées.
