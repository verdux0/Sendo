# Clave de desarrollo

`sendo-dev.jks` firma los APK de depuración y de las versiones 0.x, para que cada APK
nuevo se instale encima del anterior sin desinstalar.

- Contraseña del almacén y de la clave: `sendo-dev`, alias `sendo-dev`.
- Es una clave **pública dentro del repositorio**: no sirve para Google Play ni para la 1.0.
- Antes de publicar en Google Play se creará una clave de subida propia, guardada fuera del
  repositorio (secreto de GitHub Actions), y se activará la firma de apps de Google Play.

# Clave propia (desde la 1.4)

Si en GitHub existen los secretos de abajo, la CI y los releases firman con la clave propia;
si no, con la de desarrollo. La clave propia nunca entra en el repositorio.

| Secreto | Qué es |
| --- | --- |
| `SENDO_KEYSTORE_BASE64` | El archivo `.jks` en base64 |
| `SENDO_KEYSTORE_PASSWORD` | Contraseña del almacén |
| `SENDO_KEY_ALIAS` | Alias de la clave (`sendo`) |
| `SENDO_KEY_PASSWORD` | Contraseña de la clave (la misma que la del almacén) |

Crearla (una vez, en tu ordenador, con Java instalado):

```
keytool -genkeypair -v -keystore sendo-release.jks -alias sendo -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 sendo-release.jks > sendo-release.txt     # en Mac: base64 -i sendo-release.jks -o sendo-release.txt
```

Guarda `sendo-release.jks` y su contraseña en un sitio seguro: si se pierden, las versiones
nuevas no se podrán instalar encima de las viejas. Al cambiar de la clave de desarrollo a la
propia hay que desinstalar Sendo una vez.
