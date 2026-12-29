# Gestion des congés

Dans Outils > Paramètres, section Congés, l'administration crée les types avec un
libellé et l'indicateur « Congés rémunéré ». La page Paramètres regroupe les sections
Planning et Congés et prévoit un emplacement pour de futures sections.
Un type peut être désactivé pour ne plus être proposé aux chauffeurs, sans modifier
les demandes existantes. Il n'y a plus de soldes ni de compteurs.

Sur mobile, un chauffeur choisit un type actif et une période aux bornes incluses,
matin ou après-midi. La date de début ne peut pas être passée (heure de Paris).
Les demandes en attente ou validées d'un même chauffeur ne peuvent pas se
chevaucher. Le chauffeur consulte ses demandes et leurs statuts ; le motif
facultatif d'un refus est visible après actualisation.

Un opérateur accepte ou refuse les demandes en attente, sans décompte ni sélection
de compteur. Une décision déjà enregistrée ne peut pas être modifiée. Le calendrier
mensuel affiche les demandes en attente et les congés validés, avec accès au détail
et à la décision. Les demandes refusées restent visibles dans la liste.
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
