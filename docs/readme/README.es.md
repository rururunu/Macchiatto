# Macchiatto Desktop

[English](../../README.md) · [简体中文](README.zh-CN.md) · [日本語](README.ja.md) · [Deutsch](README.de.md) · [Русский](README.ru.md) · [Français](README.fr.md) · **Español**

Macchiatto es un cliente MQTT de escritorio basado en [MQTT-Macchiatto](https://github.com/rururunu/MQTT-Macchiatto). Abre cada bróker en una pestaña, sigue los mensajes en tiempo real y compara el contenido JSON con el mensaje anterior del mismo tema.

**Windows x64** · **v1.0.0** · [Descargas](https://github.com/rururunu/Macchiatto/releases) · [Guía técnica (en inglés)](../TECHNICAL.md)

![Dos conexiones, suscripciones por colores, mensajes entrantes y salientes y editor JSON](../screenshots/es/workspace.png)

## Instalación

Ejecuta el **MSI** o descomprime el **ZIP para Windows** completo y abre `Macchiatto.exe`. Ambos paquetes incluyen Java. Elige el idioma al iniciar la aplicación por primera vez o más tarde en **Ajustes → Idioma**.

## Envía tu primer mensaje

Usa un bróker de prueba. Si tienes Docker Desktop, ejecuta [.\tools\start-emqx.ps1](../../tools/start-emqx.ps1) en PowerShell desde la raíz del proyecto para iniciar EMQX en tu equipo.

1. Pulsa **Ctrl+K** o usa el asistente inicial. Asigna un nombre a la conexión, introduce `tcp://127.0.0.1:1883` para EMQX local y selecciona **Guardar y conectar**.
2. Pulsa **Ctrl+N** y suscríbete a `macchiatto/test` con QoS 1.
3. En **Tema de destino**, escribe `macchiatto/test`. Elige **JSON** e introduce `{"temperature":23.6}`. Pulsa **Enter** para publicar o **Ctrl+Enter** para insertar una línea.

Con EMQX local verás el mensaje enviado a la derecha y la copia recibida a la izquierda. Usa **Ctrl+F** para filtrar los mensajes. Desplázate hacia arriba para pausar el desplazamiento automático mientras sigues recibiendo mensajes.

| Consultar el historial en modo oscuro | Elegir idioma y color principal |
| --- | --- |
| ![Consultar el historial en modo oscuro](../screenshots/es/history.png) | ![Elegir idioma y color principal](../screenshots/es/settings.png) |

**Historial local** · Cada conexión guarda hasta 100 000 mensajes o unos 64 MiB en SQLite sin cifrar. **Ctrl+E** exporta toda la caché, incluidos los mensajes ocultos por los filtros. Borrar los mensajes también elimina el historial local de la conexión.

**Ejecución desde el código fuente** · Configura JDK 25 y JetBrains Runtime 25 y ejecuta `.\gradlew.bat run`. Consulta la [guía técnica](../TECHNICAL.md) para ver la configuración, la arquitectura, las pruebas y la creación de paquetes.
