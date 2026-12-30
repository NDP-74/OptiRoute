# Déclaration des frais conducteurs

## Principe

Un coût référentiel peut être marqué « À confirmer par le conducteur ». Le mobile
ne reçoit que l'identifiant et le libellé du type d'action, jamais sa valeur.
Les confirmations n'ont aucun effet sur le calcul des coûts existants.

Le conducteur voit les actions estimées en attente dans Vérification et peut
les confirmer ou les décliner. La feuille de fin de mois permet de naviguer
entre les mois et d'afficher l'historique. Une action peut aussi être déclarée
manuellement pour une date non future ; elle est immédiatement confirmée.
L'échéance est fixée un mois civil après la création en heure de Paris ; un
retard est indicatif et ne bloque pas la réponse.

Le site affiche, par conducteur et par mois, un calendrier et un résumé des
actions estimées, confirmées, déclinées, en attente et ajoutées manuellement.
Chaque journée affiche au plus trois frais et le nombre d'autres frais éventuels ;
un clic ouvre le détail de tous les frais de cette journée.
Une déclaration manuelle n'est pas automatiquement fusionnée avec une estimation.

## Stockage et génération

`cost_parameter.requires_driver_confirmation` active le dispositif pour un
type de coût. `driver_fee` conserve le conducteur, le type, une copie du libellé,
la date, l'origine, l'état, les dates de création, d'échéance et de réponse,
ainsi que l'identifiant du trajet source pour les estimations. Les frais ne sont
pas supprimés lorsqu'ils sont confirmés ou déclinés. Un paramètre déjà utilisé
par un frais ne peut pas être supprimé ; il peut être désactivé.
Un conducteur associé à des frais ne peut pas être supprimé.

Un traitement périodique examine les trajets affectés et terminés avant le
début du jour courant en Europe/Paris. Il utilise les coûts effectivement
applicables calculés par le moteur existant et crée une confirmation en attente
pour chaque paramètre marqué appliqué au trajet. Seuls les trajets terminés après
la date d'activation configurée sont pris en compte ; aucun historique antérieur
n'est généré. La date de l'action est celle du départ du
trajet. Un trajet est traité une seule fois, même si aucun frais n'est généré ;
la modification ultérieure du trajet ou du référentiel ne réécrit pas les frais
ni ne relance ce traitement. Les erreurs sont journalisées et retentées après
30 minutes. `route.fees_processed_at` conserve la date de traitement et
`route.fees_retry_at` la prochaine tentative après échec. La création des frais
et l'enregistrement du traitement sont atomiques ; après un échec annulé, la
nouvelle tentative est enregistrée séparément.

Le traitement crée au maximum une ligne par paramètre et par trajet ; la
réconciliation des actions journalières ou nocturnes réparties entre plusieurs
trajets n'est pas encore implémentée. Ainsi, plusieurs trajets peuvent générer
plusieurs lignes pour une même action estimée. Les suppressions de trajets ne
suppriment pas les frais historiques.

## Déploiement

Avant le démarrage du backend mis à jour sur PostgreSQL :

1. Sauvegarder la base et arrêter les anciennes versions du backend.
2. Choisir une date d'activation fixe, avec décalage horaire. Si l'ancienne
   table `driver_fee_generation_settings` existe et contient une ligne, il faut
   conserver sa date d'activation :

   ```sql
   SELECT to_regclass('driver_fee_generation_settings');
   -- Exécuter uniquement si la requête précédente renvoie le nom de la table.
   SELECT to_char(activated_at, 'YYYY-MM-DD"T"HH24:MI:SS.USTZH:TZM')
   FROM driver_fee_generation_settings WHERE id = 1;
   ```

   Si cette table ou sa ligne n'existe pas, choisir le moment de l'activation :

   ```sql
   SELECT to_char(clock_timestamp(), 'YYYY-MM-DD"T"HH24:MI:SS.USTZH:TZM');
   ```

3. Dans **la même connexion SQL** que le script, définir la date choisie avec
   `SET optiroute.driver_fees_activated_at = '2026-12-29T19:00:00+01:00';`
   en remplaçant l'exemple par la date retenue, puis exécuter
   [`2026-12-29-driver-fees.sql`](../backend/src/main/resources/db/manual/2026-12-29-driver-fees.sql).
   Le script reprend les traitements et nouvelles tentatives des anciennes tables
   techniques si elles existent, puis les supprime. Il conserve les frais. Si
   l'ancienne date d'activation existe et diffère de la date fournie, toute la
   migration est annulée. Les scripts `db/manual` ne s'exécutent pas automatiquement.
4. Configurer `DRIVER_FEES_ACTIVATED_AT` avec la **même date** dans l'environnement
   du backend et la conserver lors des redémarrages et déploiements suivants.
   Sans cette variable, la génération automatique est désactivée et un avertissement
   est journalisé ; les déclarations manuelles restent disponibles. Une date invalide
   empêche le démarrage du backend.

Le traitement s'exécute quand au moins un coût actif est marqué ; il traite jusqu'à
100 trajets par passage, toutes les cinq minutes par défaut
(`driver-fees.generation-delay-ms`).
