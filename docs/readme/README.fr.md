# Macchiatto Desktop

[English](../../README.md) · [简体中文](README.zh-CN.md) · [日本語](README.ja.md) · [Deutsch](README.de.md) · [Русский](README.ru.md) · **Français** · [Español](README.es.md)

Macchiatto est un client MQTT de bureau basé sur [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto). Ouvrez chaque broker dans un onglet, suivez les messages en direct et comparez le contenu JSON au message précédent du même sujet.

**Windows x64** · **v1.0.0** · [Téléchargements](https://github.com/rururunu/Macchiatto/releases) · [Guide technique (en anglais)](../TECHNICAL.md)

![Deux connexions, abonnements en couleur, messages reçus et publiés et éditeur JSON](../screenshots/fr/workspace.png)

## Installation

Lancez le **MSI** ou extrayez toute l’archive **ZIP pour Windows** et ouvrez `Macchiatto.exe`. Java est inclus dans les deux versions. Choisissez la langue au premier lancement ou plus tard dans **Réglages → Langue**.

## Envoyer un premier message

Utilisez un broker de test. Si Docker Desktop est installé, lancez EMQX en local en exécutant [.\tools\start-emqx.ps1](../../tools/start-emqx.ps1) dans PowerShell à la racine du projet.

1. Appuyez sur **Ctrl+K** ou utilisez l’assistant de démarrage. Nommez la connexion, saisissez `tcp://127.0.0.1:1883` pour EMQX en local et cliquez sur **Enregistrer et connecter**.
2. Appuyez sur **Ctrl+N** et abonnez-vous à `macchiatto/test` avec QoS 1.
3. Dans **Sujet cible**, saisissez `macchiatto/test`. Choisissez **JSON** et saisissez `{"temperature":23.6}`. Appuyez sur **Entrée** pour publier ou sur **Ctrl+Entrée** pour passer à la ligne.

Avec EMQX en local, le message publié apparaît à droite et sa copie reçue à gauche. Utilisez **Ctrl+F** pour filtrer les messages. Remontez dans la liste pour suspendre le défilement sans interrompre la réception.

| Consulter l’historique en mode sombre | Choisir la langue et la couleur d’accent |
| --- | --- |
| ![Consulter l’historique en mode sombre](../screenshots/fr/history.png) | ![Choisir la langue et la couleur d’accent](../screenshots/fr/settings.png) |

**Historique local** · Chaque connexion conserve jusqu’à 100 000 messages ou environ 64 Mio dans une base SQLite non chiffrée. **Ctrl+E** exporte tout le cache, y compris les messages masqués. Effacer les messages supprime aussi l’historique local de la connexion.

**Exécuter depuis les sources** · Configurez le JDK 25 et JetBrains Runtime 25, puis lancez `.\gradlew.bat run`. Le [guide technique](../TECHNICAL.md) décrit la configuration, l’architecture, les tests et la création des paquets.
