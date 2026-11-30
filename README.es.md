# 7tv2w

[English](README.md) · **Español**

App de Android que convierte emotes de 7TV en packs de stickers de WhatsApp,
estáticos y animados. Los emotes se eligen de un canal de Twitch, de la
búsqueda en todo 7TV o de varios sitios a la vez, para hacer packs por tema.

Existe una app parecida,
[7TV-for-WhatsApp](https://github.com/gthvmt/7TV-for-WhatsApp), pero está
abandonada y en Android 17 se cierra al abrirla. Sirve como referencia de
ideas, sin copiar su código, que es GPL-3.0.

7tv2w es un proyecto independiente. No está afiliada a 7TV, Twitch ni
WhatsApp, ni cuenta con su respaldo, y esos nombres son marcas de sus dueños.
Los emotes pertenecen a quienes los crearon: la app no incluye ninguno, solo
descarga a tu teléfono los que tú eliges, y lo que hagas con esos stickers es
cosa tuya.

## Instalar

Descarga el APK de la
[última versión](https://github.com/mateozariquiey/7tv2w/releases) y ábrelo en
el teléfono. Necesita Android 11 o posterior y tener WhatsApp instalado. La
app no está en ninguna tienda, así que Android te pedirá permiso para instalar
desde el navegador o el gestor de archivos con el que la abras.

## Cómo funciona

```mermaid
flowchart LR
    A[Nombre del canal] --> B[Búsqueda de 7TV<br/>nombre → ID de Twitch]
    B --> C[API de 7TV<br/>emotes del canal]
    H[Tema o nombre<br/>«cat», «pepe»…] --> I[Búsqueda en todo 7TV<br/>de más a menos usados]
    C --> D[Elegir emotes<br/>de 3 a 30 por pack]
    I --> D
    D --> E[Descargar y convertir<br/>WebP 512×512]
    E --> F[Pack guardado<br/>en el teléfono]
    F --> G[«Añadir a WhatsApp»]
```

Todo ocurre en el teléfono, sin servidor propio ni cuentas. La app busca el
canal, enseña sus emotes separados en estáticos y animados, y con los que
elijas crea un pack que se queda guardado en la app. También se puede buscar
en todo 7TV, que empieza por los emotes más usados y busca a la vez por nombre
y por etiqueta. Los emotes elegidos se conservan al cambiar de canal o de
búsqueda, así que un pack puede juntar emotes de varios sitios. Un emote animado también
puede ir en un pack de estáticos, con el interruptor «Incluir animados en
fijo», que usa la imagen fija que 7TV guarda de cada uno (su primer
fotograma). WhatsApp no recibe los
archivos: se los pide a la app cuando añades el pack y puede volver a pedirlos
después, así que conviene no borrar de la app los packs que uses.

## Lo que exige WhatsApp

Cada sticker es un WebP de 512×512 con fondo transparente, de 100 KB como
máximo si es estático y de 500 KB si es animado (con una duración máxima de
10 segundos y al menos 8 ms por fotograma). Los packs llevan de 3 a 30
stickers, un icono de 96×96 que no pase de 50 KB, y no pueden mezclar stickers
estáticos y animados.

## Decisiones de arquitectura

- **Solo 7TV.** Los emotes propios de Twitch quedan fuera. Su API oficial pide
  registrar una aplicación e iniciar sesión, y con los de 7TV basta.
- **Sin backend.** La API de 7TV es pública y no pide autenticación, así que la
  app habla con ella directamente y no hay ningún secreto que guardar.
- **Conversión en Kotlin, sin librerías nativas.** Android sabe comprimir una
  imagen a WebP, pero no sabe leer ni escribir los fotogramas de un WebP
  animado. Un WebP animado es un contenedor con un WebP pequeño por
  fotograma, así que la app lo desmonta, compone cada fotograma, lo escala a
  512×512, lo vuelve a comprimir con `Bitmap.compress` y monta el contenedor
  de nuevo. Medido con emotes reales, el resultado pesa prácticamente lo
  mismo que con el codificador de animación de `libwebp`, y evita compilar
  código nativo.
- **Los animados que no caben se recortan.** Un emote largo o con mucho
  movimiento no baja de 500 KB a 512×512 con ningún codificador. La app prueba
  primero con menos calidad y después quitando fotogramas, corta la animación
  a los 10 segundos, y si aun así no cabe lo deja fuera del pack y lo dice.
- **Sin contenido para adultos en la búsqueda.** Al buscar en todo 7TV se
  piden solo los emotes que 7TV no marca como contenido para adultos. Los
  emotes de un canal se enseñan tal como los tiene el canal.
- **Los packs son carpetas.** Cada pack es una carpeta con sus WebP, el icono
  y un `pack.json`, dentro del almacenamiento privado de la app. No hay base
  de datos.

## Código

Es un proyecto de Gradle con un solo módulo, `app`, en Kotlin y Jetpack
Compose. El código está en `app/src/main/java/io/github/mateozariquiey/seventv2w`:

| Paquete | Qué hace |
| --- | --- |
| `seventv` | Cliente de la API de 7TV: buscar canales, listar sus emotes y buscar emotes en todo 7TV. |
| `webp` | Lee y escribe el contenedor WebP (los trozos RIFF y los fotogramas). |
| `sticker` | Convierte un emote en sticker y guarda los packs en disco. |
| `whatsapp` | El `ContentProvider` que WhatsApp consulta y el botón de añadir. |
| `ui` | Las pantallas, en Compose. |

## Compilar y probar

Hacen falta el JDK 21 y el SDK de Android (plataforma 36), con `JAVA_HOME` y
`ANDROID_HOME` apuntando a ellos:

```bash
export JAVA_HOME=/ruta/al/jdk ANDROID_HOME=/ruta/al/sdk-de-android
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk, firmada con la clave de depuración
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk, firmada con la clave propia
./gradlew testDebugUnitTest        # tests que no necesitan Android
./gradlew connectedDebugAndroidTest  # tests en un emulador o teléfono conectado
adb install -r app/build/outputs/apk/release/app-release.apk
```

La de depuración (`io.github.mateozariquiey.seventv2w.debug`, «7tv2w debug») y
la release (`io.github.mateozariquiey.seventv2w`, «7tv2w») conviven en el mismo
teléfono, y WhatsApp las trata como dos apps de stickers distintas.

Los tests de `app/src/test` cubren lo que es lógica pura (el contenedor WebP,
la lectura de las respuestas de 7TV y el reparto del límite de tamaño). Los de
`app/src/androidTest` necesitan un dispositivo, porque usan el codificador
WebP de Android y el `ContentProvider`.

Con más de un dispositivo conectado por adb, `ANDROID_SERIAL=<dispositivo>`
elige en cuál se instala y se prueba. Las imágenes de prueba de
`app/src/test/resources` las genera `tools/fixtures.py`.

## La firma

La release se firma con una clave propia que nunca entra en el repo. Android
solo instala una versión nueva encima de otra firmada con la misma clave: si
se pierde, para actualizar la app habrá que desinstalarla, y con ella se van
sus packs. Para firmar la tuya hace falta una ficha `firma.properties` con
`archivo` (el almacén PKCS12), `alias` y `contrasena`, en
`~/.local/share/7tv2w/firma/` o en la ruta que indiques con
`./gradlew assembleRelease -Pseventv2w.firma=/ruta/firma.properties`. Sin la
ficha, Gradle avisa y la release sale sin firmar (`app-release-unsigned.apk`),
que no se puede instalar.

## Licencia

El código se publica con la [licencia MIT](LICENSE).
