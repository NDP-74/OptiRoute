# Gestion des absences : première étape

La page Administration > Gestion des absences permet de créer et désactiver des types,
consulter les demandes et saisir les compteurs des conducteurs. Aucun type ou solde
n'est créé automatiquement. Les comptes opérateurs ont seuls accès à ces fonctions.

Les soldes sont exprimés en jours, avec deux décimales au maximum ; une demi-journée
saisit `0,5` ou `0.5` selon le navigateur. Les soldes négatifs sont acceptés. Chaque
conducteur peut avoir un compteur RC sans période et plusieurs compteurs CP dont les
périodes incluses ne se chevauchent pas. Les soldes initiaux et corrections sont
renseignés manuellement, sans historique des corrections ; deux modifications
concurrentes sont détectées.
Les périodes sont affichées telles quelles : aucune classification automatique
« CP en cours / N+1 », acquisition, report ou expiration n'est encore appliquée.

Les chauffeurs créent leurs demandes depuis le mobile :
seuls les types actifs sont proposés, les dates sont incluses et les bornes peuvent
être le matin ou l'après-midi. Les demandes en attente ou validées ne peuvent pas
se chevaucher pour un même conducteur ; deux demi-journées distinctes sont possibles
le même jour. Le serveur utilise la date du jour à Paris pour interdire les dates
de début passées. La liste contient toutes les demandes du chauffeur avec leur statut.
Un opérateur peut accepter ou refuser une demande en attente ; un motif facultatif
de refus est visible par le chauffeur. La décision, sa date et son auteur sont
enregistrés. Une demande déjà traitée ne peut pas être traitée une deuxième fois.
L'acceptation débite le compteur CP choisi par l'opérateur ou le compteur RC du
conducteur. Le type doit être associé à CP ou RC ; un type sans compteur peut être
associé depuis le site. Si le compteur n'existe pas, l'acceptation est bloquée.

Le décompte inclut les demi-journées de début et de fin, hors samedis, dimanches et
jours fériés légaux de France métropolitaine (hors jours spécifiques
Alsace-Moselle). La liste des jours fériés correspond au
[calendrier du secteur privé](https://entreprendre.service-public.gouv.fr/vosdroits/F2405).
Une demande dont le décompte est nul ne peut pas être acceptée. Les soldes négatifs
sont autorisés et affichés avant confirmation. Les trajets affectés ne sont pas
contrôlés. Les demandes déjà acceptées avant cette évolution ne sont pas débitées
rétroactivement ; leur débit enregistré reste vide. La quantité débitée et le
compteur sont conservés avec chaque nouvelle acceptation ; une future annulation
devra explicitement les utiliser pour rétablir le solde. Le calendrier n'est pas
encore disponible.

## Base PostgreSQL

Avant le premier démarrage de cette version du backend, après sauvegarde, exécuter
`backend/src/main/resources/db/manual/2026-12-26-absence-management.sql` sur la
base cible avec un compte habilité. Ce script crée les trois tables et leurs index ;
il ne modifie pas les données existantes. Il doit être exécuté avant que Hibernate
ne crée les tables, afin que les contraintes SQL soient présentes. Le script échoue
si l'une de ces tables existe déjà : dans ce cas, vérifier le schéma avant toute
intervention, sans supprimer les tables existantes. Les périodes CP
ne se chevauchent pas grâce au verrouillage du conducteur par l'API ; toute autre
écriture en base doit respecter la même règle.

Après cette première migration et avant le démarrage du nouveau backend, exécuter
`backend/src/main/resources/db/manual/2026-12-27-absence-half-days.sql`. Elle ajoute
les demi-journées et conserve les demandes existantes comme journées entières
(matin à après-midi). Sauvegarder la base avant toute migration. La création mobile
est sérialisée par conducteur ; les autres écritures futures devront utiliser le
même verrou pour éviter les demandes concurrentes en chevauchement.

Enfin, avant le démarrage du nouveau backend, exécuter une fois
`backend/src/main/resources/db/manual/2026-12-28-absence-debits.sql`. Cette
migration ajoute le compteur et la quantité débités, sans modifier les soldes ou
les demandes déjà traitées. Elle suppose les deux migrations précédentes appliquées.
