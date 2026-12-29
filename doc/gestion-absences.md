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

## Base PostgreSQL

Sauvegarder la base avant toute intervention, et arrêter les anciennes versions
du backend. Pour une installation sans tables de congés, exécuter
`backend/src/main/resources/db/manual/2026-12-26-absence-management.sql`.

Pour une base existante avec l'ancien module, exécuter à la place
`backend/src/main/resources/db/manual/2026-12-29-absence-reset.sql` avant de
démarrer le nouveau backend. **Ce script supprime définitivement toutes les
demandes, tous les types et tous les compteurs existants**. Il suppose que les
tables de l'ancien module existent et que les colonnes de demi-journée sont déjà
présentes. Recréer ensuite les types manuellement. Aucun script n'est exécuté
automatiquement.

Pour une base déjà équipée du module sans compteurs, appliquer
`backend/src/main/resources/db/manual/2026-12-29-absence-type-deletion.sql` avant
le démarrage du nouveau backend. Pour une migration depuis l'ancien module,
l'appliquer après le script de réinitialisation. Ce script retire uniquement
la colonne d'activation : les types auparavant désactivés deviennent disponibles.
Les demandes et les types ne sont pas supprimés par ce script.
