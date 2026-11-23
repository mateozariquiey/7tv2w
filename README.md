# 7tv2w

Convierte emotes de Twitch y de 7TV en stickers de WhatsApp para Android.

Es un proyecto personal para aprender, sobre todo a trabajar con APIs REST
(la de 7TV y la de Twitch). Si llega a funcionar bien, se publicará como
código abierto. Existe una app parecida,
[7TV-for-WhatsApp](https://github.com/gthvmt/7TV-for-WhatsApp), pero está
abandonada y en Android 17 se cierra al abrirla, porque trae una versión de
`androidx.window` de 2023 que ya no encaja con el sistema. Sirve como
referencia de ideas, sin copiar su código, que es GPL-3.0.

## Cómo funciona

```mermaid
flowchart LR
    A[Canal de Twitch] --> B[API de Twitch<br/>nombre → ID y emotes del canal]
    A --> C[API de 7TV<br/>set de emotes del canal]
    B --> D[Descargar imágenes]
    C --> D
    D --> E[Convertir a sticker<br/>WebP 512×512]
    E --> F[App Android<br/>«Añadir a WhatsApp»]
```

WhatsApp exige que cada sticker sea un WebP de 512×512 con fondo
transparente, de 100 KB como máximo si es estático y de 500 KB si es
animado (con una duración máxima de 10 segundos y al menos 8 ms por
fotograma). Los packs llevan de 3 a 30 stickers, un icono de 96×96 que no
pase de 50 KB y no pueden mezclar stickers estáticos y animados.

## Fases

Las primeras fases son un programa de terminal en Python, para aprender las
APIs y la conversión sin pelearse a la vez con Android. Se pasa a la
siguiente cuando se entiende lo hecho y se puede cambiar algo pequeño sin
ayuda.

### 1. Emotes de 7TV de un canal

Dado el ID de Twitch de un canal, listar sus emotes de 7TV con el nombre, si
son animados y la URL de la imagen más grande.

- **Aprendizaje:** peticiones HTTP, códigos de estado, JSON, explorar una API
  con `curl` o el navegador antes de programar.
- **Comprobación:** probar con un canal sin cuenta en 7TV y con un ID que no
  existe, explicar por qué 7TV responde igual en ambos casos, y contemplar un
  canal con cuenta en 7TV pero sin `emote_set` activo o con el set vacío.

### 2. Emotes de Twitch de un canal

Pasar del nombre del canal a su ID y listar sus emotes propios con la API
oficial de Twitch (Helix).

- **Aprendizaje:** registrar una aplicación, autenticación OAuth con
  *client credentials*, cabeceras, tokens que caducan y secretos fuera de Git
  (en un `.env`).
- **Comprobación:** que el programa avise de forma clara si falta el `.env`
  o si el token no es válido.
- **Requisito:** para registrar la aplicación en la
  [consola de desarrolladores](https://dev.twitch.tv/console) hace falta una
  cuenta de Twitch con el correo verificado y la verificación en dos pasos.

### 3. Juntar las dos fuentes

Con solo el nombre del canal, obtener los emotes de Twitch y de 7TV y
descargarlos a una carpeta.

- **Aprendizaje:** organizar el código en funciones y módulos, descargas,
  errores de red y reintentos.

### 4. Convertir a sticker

Escalar cada emote a 512×512 con fondo transparente y comprimirlo hasta que
quepa en el límite de WhatsApp, primero los estáticos y después los animados
(respetando los límites de duración y separando packs estáticos de animados).

- **Aprendizaje:** procesado de imágenes con Pillow, fotogramas y duración de
  una animación, buscar la calidad máxima que cumple un límite.
- **Comprobación:** emotes anchos, emotes pixel art y un animado largo que
  no baje de 500 KB a la primera.

### 5. App Android mínima

Una app en Kotlin, a partir del
[ejemplo oficial de WhatsApp](https://github.com/WhatsApp/stickers/tree/main/Android),
que añada a WhatsApp un pack fijo generado en la fase 4.

- **Aprendizaje:** proyecto Android, `ContentProvider`, instalar y depurar en
  el teléfono con adb.

### 6. Todo en la app

Buscar el canal desde la app, elegir emotes, convertirlos y añadirlos como
pack. Después, publicar el repo y la APK.

Antes de empezar esta fase hay que elegir arquitectura, porque una APK pública
no puede incluir un `client_secret` de Twitch y Android no codifica WebP
animado de serie:

- **Con backend propio en Python:** reutilizar las fases 1 a 4 en una API REST
  propia que guarde el secreto y convierta los stickers (requiere alojar el
  servidor si la app es pública).
- **Todo en el teléfono:** usar el flujo OAuth de Twitch para clientes
  públicos (con inicio de sesión del usuario) y una librería nativa para
  generar WebP animado en Android.

## Uso

Hace falta [uv](https://docs.astral.sh/uv/).

```bash
uv run main.py
```

## Punto de reanudación

Fase 1, sin empezar.
