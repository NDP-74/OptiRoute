# Logique de calcul des coûts

Trois axes : **driver**, **véhicule**, **structure**. Chacun combine des valeurs prédéfinies
(entités : conducteur, tracteur, semi-remorque) et des frais optionnels issus des
`Données référentielles` (`CostParameterEngine`, catégories DRIVER / VEHICLE / STRUCTURE).

Les jours ouvrés utilisés pour les coûts excluent les samedis, dimanches et les 11 jours
fériés nationaux français, y compris les fêtes mobiles calculées à partir de Pâques.
Les jours fériés locaux ne sont pas inclus. Le calendrier de chaque année est conservé
en mémoire et utilisé pour les calculs annuels, mensuels et sur une période.
Un trajet effectué un jour non ouvré reçoit néanmoins ses coûts habituels ; sans trajet,
aucun salaire journalier ni amortissement de véhicule non affecté n'est ajouté ce jour-là.

## DriverCostService
- Coût conducteur par trajet = coût conducteur journalier × (durée trajet / durée journée totale) + frais conducteur optionnels
- Coût conducteur journalier = coût conducteur annuel / nb jours ouvrés annuels

## VehicleCostService
- Coût véhicule par trajet = amortissement par trajet + coût d'entretien par trajet + frais véhicule optionnels
- Amortissement par trajet = amortissement journalier × (km trajet / km total journalier)
- Amortissement journalier = coût d'achat / nb jours ouvrés sur la période d'amortissement
- Coût d'entretien par trajet = coût d'entretien (€/km, champ `maintenanceCostPerKm`) × km du trajet
  - appliqué au tracteur et à la semi-remorque (somme des deux)
- Carburant et péages (HERE) sont aussi ajoutés à la catégorie véhicule (hors périmètre de la formule ci-dessus).
- Les coûts des nouveaux trajets sont calculés et enregistrés hors taxes : prix du gazole HT par litre =
  prix TTC / 1,20 − 0,6075 €, puis multiplié par les litres consommés ; péages HT = péages TTC / 1,20.
  Les montants finaux sont arrondis au centime. Les trajets déjà enregistrés ne sont pas modifiés
  automatiquement, mais leurs coûts sont mis à jour en HT lors d'un recalcul.
- Le détail d'un service fournit également les coûts routiers enregistrés (`routingCosts`) pour
  chaque trajet et pour le trajet sélectionné : carburant, péages et leur somme. Ce total routier
  ne comprend pas les autres coûts du véhicule, du conducteur ou de structure. Dans la modale
  du service, les montants des différents trajets sont additionnés.

## StructureCostService
- Coût de structure par trajet = frais de structure optionnels

## Vue planning

La consultation du planning calcule les coûts par lot (`TransportCostService.calculateAll`) :
les trajets voisins nécessaires aux contextes journaliers, événements, véhicules et paramètres
de coûts sont chargés en groupe plutôt que relus pour chaque trajet. Le calcul individuel reste
utilisé pour le détail d'un transport.

La page Synthèse réutilise la période et la vue du planning. Elle regroupe les coûts et le CA
des trajets par chauffeur et par jour de départ, et affiche le résultat (CA moins coûts).
L'option `includeDailyCosts` de l'API du planning ajoute les salaires des jours sans trajet et
l'amortissement des véhicules non utilisés par jour. Pour ces véhicules, les différences entre
amortissements cumulés arrondis garantissent que les montants journaliers totalisent le coût
de la période affiché dans le planning. La ligne Total du planning affiche le même résultat
journalier que la synthèse, pour les lignes de la vue sélectionnée.
Dans la synthèse, chaque cellule affiche seulement le résultat ; un clic ouvre le détail
financier et les trajets correspondant au chauffeur, au jour ou au total sélectionné.

Les index complémentaires sont dans
[`2026-11-17-add-planning-query-indexes.sql`](../backend/src/main/resources/db/manual/2026-11-17-add-planning-query-indexes.sql).
Ils doivent être exécutés une fois sur chaque base existante : `spring.jpa.hibernate.ddl-auto`
ne lance pas les scripts du dossier `db/manual`. L'affichage SQL Hibernate est désactivé par défaut ;
`SPRING_JPA_SHOW_SQL=true` peut toujours le réactiver localement.
