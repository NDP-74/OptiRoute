# Gestion des congés

Dans Outils > Paramètres, section Congés, l'administration crée les types avec un
libellé et l'indicateur « Congés rémunéré ». La page Paramètres regroupe les sections
Planning et Congés et prévoit un emplacement pour de futures sections.
Le bouton Modifier permet de changer le libellé et l'indicateur de rémunération,
y compris pour un type utilisé. Ces modifications s'appliquent également au type
affiché dans les demandes existantes. Les libellés doivent rester uniques.
Un type peut être supprimé uniquement s'il n'est utilisé par aucune demande,
quel que soit son statut. La suppression retire le type des choix du mobile.
Il n'y a plus de notion d'activation des types, de soldes ni de compteurs.

Sur mobile, un chauffeur choisit un type existant et une période aux bornes incluses,
matin ou après-midi. La date de début ne peut pas être passée (heure de Paris).
Les demandes en attente ou validées d'un même chauffeur ne peuvent pas se
chevaucher. Le chauffeur consulte ses demandes et leurs statuts ; le motif
facultatif d'un refus est visible après actualisation.
La page affiche d'abord les demandes en attente ou validées dont la date de fin
n'est pas passée, par date de début croissante. L'historique regroupe ensuite
les demandes terminées, refusées ou annulées, par date de fin décroissante.
Le bouton « Nouvelle demande de congé » ouvre le formulaire ; après un envoi
réussi, le chauffeur revient à ses demandes. Un retour sans envoi conserve le brouillon.

Un opérateur accepte ou refuse les demandes en attente, sans décompte ni sélection
de compteur. Une décision déjà enregistrée ne peut pas être modifiée. Le calendrier
mensuel affiche les demandes en attente et les congés validés : une ligne par
conducteur et une colonne fine par jour, avec une carte continue par demande.
Les week-ends sont masqués pour laisser plus de largeur aux jours ouvrés.
Les cartes restent continues lorsqu'une demande traverse un week-end, sont
limitées au mois affiché et respectent les demi-journées. Une demande portant
uniquement sur un week-end reste consultable dans la liste, mais pas dans la grille.
Un clic ouvre le détail et permet de traiter une demande en attente.
Le planning et la liste sont réunis sur la même page ; le bouton Actualiser les
congés recharge les deux. La liste affiche par défaut les demandes en attente ; les autres
statuts, y compris les demandes refusées, sont accessibles avec le filtre.
L'indicateur de rémunération est enregistré sur le type ; aucun calcul de paie ni
contrôle des trajets affectés n'est réalisé par cette fonctionnalité.

## Planning et synthèse financière

Le planning des transports et sa synthèse prennent en compte uniquement les
congés validés qui recouvrent la période affichée, pour les conducteurs de la vue.
Un congé non rémunéré annule le salaire d'une journée complète et le réduit
de moitié pour une demi-journée. Deux demi-journées non rémunérées sur la même
date annulent le salaire de la journée. Un congé rémunéré ne réduit pas le salaire.
Sans trajet, aucun salaire journalier n'est compté les week-ends et jours fériés nationaux.

Le backend applique ces réductions au salaire journalier sans trajet et à la
ligne salaire des trajets, selon leur date de départ en heure de Paris.
Les autres coûts chauffeur, les coûts véhicule et structure, ainsi que le chiffre
d'affaires sont conservés. Les totaux journaliers, de période et leurs détails
utilisent les mêmes montants ajustés dans les deux vues.

Le planning affiche une carte par demande de congé, couvrant les jours concernés
de la période affichée, avec le libellé, les demi-journées de début et de fin
et l'indication de rémunération. Les cartes de congé sont séparées des
trajets pour rester lisibles même si un trajet est encore affecté au conducteur.
Un clic ouvre un panneau latéral avec le conducteur, le type, la période complète,
la date de demande et la règle de rémunération. Aucune migration supplémentaire
n'est nécessaire.

## Base PostgreSQL

Le module utilise uniquement les tables `absence_type` et `absence_request`.
Seule `absence_request` conserve `created_at`, affiché dans la colonne « Demandée le ».
Il n'y a plus de `updated_at`, `decided_at` ni `decided_by_user_id`.
L'API liste les demandes par identifiant décroissant. Le statut et le motif du
refus sont conservés ; seuls les opérateurs restent autorisés à traiter les demandes.

Sauvegarder la base avant toute intervention, et arrêter les anciennes versions
du backend. Pour une installation sans tables de congés, exécuter
`backend/src/main/resources/db/manual/2026-12-26-absence-management.sql`.

Pour une base existante, exécuter uniquement
`backend/src/main/resources/db/manual/2026-12-29-absence-reset.sql` avant de
démarrer le nouveau backend. **Ce script supprime définitivement toutes les
demandes, tous les types et tous les compteurs existants**. Il suppose que les
tables de l'ancien module existent et que les colonnes de demi-journée sont déjà
présentes. Recréer ensuite les types manuellement. Aucun script n'est exécuté
automatiquement. Ce fichier regroupe les anciennes migrations de réinitialisation,
de suppression de l'activation et des horodatages ; les anciens fichiers séparés
ont été retirés. Il conserve uniquement `created_at` sur les nouvelles demandes.
