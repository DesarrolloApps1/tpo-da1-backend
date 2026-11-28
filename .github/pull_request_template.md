## Historia

Cierra DesarrolloApps1/tpo-da1#<!-- número del issue -->. Si es un PR parcial, poné "Parte de" en vez de "Cierra".

## Qué cambia

<!-- Qué hace este PR, en 2 o 3 líneas. Si cambia un endpoint, indicá request y response. -->

## Cómo se probó

- [ ] `./gradlew build` en verde
- [ ] Tests nuevos o actualizados
- [ ] Probado contra Postgres local (`docker compose up -d`)

## Uso de IA (consigna, sección 8)

Si usaste IA para este PR, respondé antes de pedir revisión:

1. **¿Qué problema resuelve este código?**
2. **¿Qué capa o responsabilidad modifica?** (routes, service, repository, data)
3. **¿Qué dependencias agrega?**
4. **¿Existe una alternativa más simple?**
5. **¿Cómo comprobamos que funciona?**
6. **¿Qué pasaría si falla?**

## Checklist

- [ ] Los DTO mantienen los mismos nombres de campo que en la app
- [ ] Ningún endpoint recibe ni guarda pausas
- [ ] Commits chicos con prefijo (`feat:`, `fix:`, `docs:`, `test:`, `refactor:`)
- [ ] Puedo explicar todo el código de este PR sin leerlo
