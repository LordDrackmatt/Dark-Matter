# Dark Matter

Aplicación Android independiente para creación musical y producción multipista.

## Estado de esta entrega

Esta entrega contiene la base Android compilable, una interfaz inicial y un importador/reproductor de audio. No es todavía un DAW completo: las herramientas de edición multipista avanzada, exportación, generación IA, separación de stems y conversión MIDI mediante grabaciones musicales requieren implementaciones adicionales y, para IA, un backend remoto.

## Compilar

El workflow `.github/workflows/android.yml` compila un APK de depuración al subir cambios a `main` o al ejecutarlo manualmente desde GitHub Actions.

## Objetivos del proyecto

- Editor multipista con edición no destructiva, mezclador y automatización.
- Importación y exportación de audio (WAV/MP3) y pistas independientes.
- Generación, extensión y remix musical mediante servicios de IA.
- Separación de voz e instrumentos en stems.
- Conversión MIDI usando grabaciones musicales de referencia completas, tanto de un instrumento como de varios, no un sampler de una sola nota.

Los servicios remotos dependerán de proveedores, capacidad de servidor y costes reales; no se puede garantizar procesamiento ilimitado gratuito.
