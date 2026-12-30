# Cuentas de Google y sincronización de TypeFlow

Estado: primera pieza de integración preparada en la rama `feature/cuentas-google-sincronizacion`.

## Objetivo

Permitir que cada persona use su cuenta de Google para identificarse y que sus trabajos, notas, tipografías, fondos y transcripciones puedan recuperarse en otro dispositivo. La cuenta debe ser el propietario de los datos; nunca se debe usar el correo electrónico como identificador interno.

## Decisión de arquitectura

TypeFlow usará Google como proveedor de identidad y Cloudflare como backend propio. No se incorpora Firebase Authentication ni Firestore en esta arquitectura.

Flujo previsto:

1. Android abre el selector oficial de credenciales con Credential Manager.
2. Google devuelve un ID token firmado.
3. Android envía ese token por HTTPS al endpoint de autenticación del Worker.
4. El Worker verifica firma, emisor, audiencia, expiración y nonce/estado cuando aplique; no confía en el correo o nombre enviados por el cliente.
5. El Worker identifica a la persona por el claim estable `sub` de Google y crea/recupera su usuario en D1.
6. El Worker entrega una sesión propia de TypeFlow, de corta duración y renovable.
7. Las operaciones de datos se autorizan usando el usuario de la sesión, nunca un `userId` arbitrario enviado por Android.

## Qué se añadió en esta primera etapa

- Dependencias de Android Credential Manager y Google ID.
- Configuración opcional del OAuth Web Client ID mediante `TYPEFLOW_GOOGLE_WEB_CLIENT_ID` (variable de entorno) o `-PtypeflowGoogleWebClientId=...` (propiedad Gradle).
- `GoogleSignInProvider`, que solicita una credencial Google y devuelve temporalmente el ID token, correo, nombre visible y foto.
- El ID token no se escribe en Room, SharedPreferences, archivos ni logs.

Esta pieza prepara el inicio de sesión en Android. **Todavía no crea una sesión autenticada de TypeFlow ni sincroniza datos**: el token debe verificarse en Cloudflare antes de tratar la cuenta como autenticada.

## Modelo de datos previsto en Cloudflare

### D1

- `users`: ID interno, Google `sub` único, correo verificado, nombre visible, foto, fechas de alta/actualización y estado.
- `user_settings`: preferencias de cuenta sincronizables.
- `projects`: trabajos/documentos/notas con `owner_user_id`, ID estable, título, tipo, contenido serializado, metadatos y marcas de tiempo.
- `scans`: transcripciones y correcciones con `owner_user_id`, ID estable, tipo, texto original, texto corregido y fechas.
- `fonts` / `font_samples`: perfiles de letra y muestras del usuario, con propiedad explícita.
- `sync_changes`: cursor o registro de cambios para sincronización incremental, si se confirma necesario.

### R2

Archivos binarios que deban estar disponibles entre dispositivos: documentos exportados, recursos de proyectos, fondos personalizados y archivos de tipografías. Los objetos deben tener claves bajo un prefijo de usuario y las descargas deben autorizarse en el Worker.

Las fotografías de escaneo no se subirán por defecto. El flujo actual solo envía la región de la foto a Gemini para transcribir y no conserva la fotografía; mantener esa minimización de datos salvo que se diseñe una función de respaldo explícita.

## Reglas de propiedad y sincronización

- Cada registro remoto lleva un propietario derivado de la sesión validada.
- Un usuario no puede leer, modificar ni borrar recursos de otro usuario.
- Los IDs locales autoincrementales de Room no son IDs globales; la migración debe añadir UUID estables antes de sincronizar.
- La app debe seguir funcionando sin conexión y conservar Room/archivos como caché local.
- Al iniciar sesión por primera vez se debe ofrecer asociar los datos locales existentes a esa cuenta, sin subirlos silenciosamente.
- La sincronización debe ser incremental, reintentable e idempotente.
- Cerrar sesión no debe borrar los datos locales. Debe detener la sincronización y permitir cambiar de cuenta sin mezclar propietarios.
- La política de conflictos (por ejemplo, revisión por versión y fecha de modificación) debe definirse antes de habilitar escritura concurrente desde varios dispositivos.

## Siguiente trabajo

1. Configurar un OAuth Client ID de tipo Web para el proyecto Android y suministrarlo a Gradle como `TYPEFLOW_GOOGLE_WEB_CLIENT_ID`.
2. Añadir pantalla de cuenta e integrar el selector de Google con estados de carga, cancelación y error.
3. Crear Worker de autenticación y validar los ID tokens del lado servidor.
4. Crear esquema D1 y sesión TypeFlow.
5. Añadir UUID y propietario a los datos locales con migración Room segura.
6. Implementar subida inicial, sincronización incremental, descarga y cambio de cuenta.
7. Proteger archivos R2 con autorización por propietario y URLs firmadas de corta duración.
8. Añadir pruebas de aislamiento entre usuarios, recuperación de sesión, modo sin conexión y conflictos.

## Configuración OAuth pendiente

En Google Cloud Console debe existir un cliente OAuth de tipo Web. Su Client ID público se configura en el entorno de compilación:

```bash
export TYPEFLOW_GOOGLE_WEB_CLIENT_ID="TU_CLIENT_ID_WEB.apps.googleusercontent.com"
```

No se debe guardar un client secret en Android, en el APK ni en GitHub. El Worker validará los tokens recibidos; el identificador OAuth no es una credencial secreta.

## Limitación actual

La implementación actual añade el proveedor Android de credenciales, no una autenticación completa. No se debe mostrar al usuario como sesión iniciada ni habilitar sincronización hasta que el Worker valide el ID token y emita una sesión propia de TypeFlow.
