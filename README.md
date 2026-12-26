# MoviFY: backend

API REST de MoviFY, una plataforma para pedir moto, taxi, domicilios y encomiendas en Buenaventura. Este repositorio tiene el backend; la web y la app móvil están en sus propios repositorios.

**Demo en línea:** [movify.dabliusoluciones.tech](https://movify.dabliusoluciones.tech/)

## Tecnologías

- Java 17 y Spring Boot 3.5
- Spring Security con JWT (jjwt) y refresh tokens, inicio de sesión con Google y control de acceso por roles
- PostgreSQL con Spring JDBC y migraciones con Flyway
- WebSocket para el seguimiento de viajes en tiempo real
- Notificaciones push (FCM), SMS (Twilio) y correo
- JUnit y pruebas de integración contra PostgreSQL
- GitHub Actions para compilar y correr las pruebas en cada push y pull request a `main`
- Docker para el despliegue

## Cifras del proyecto

| | |
| --- | --- |
| Endpoints REST | 213 |
| Pruebas automáticas | 118 |
| Migraciones de Flyway | 27 |

## Módulos

El código está en `src/main/java/com/movify/backend`, organizado por dominio. Cada módulo tiene sus controladores, servicios y DTO.

| Paquete | Qué hace |
| --- | --- |
| `autenticacion` | Registro, inicio de sesión, códigos de verificación por SMS, segundo factor y sesiones |
| `seguridad` | Filtro JWT, verificación de tokens de Google y límite de peticiones |
| `usuarios` | Datos y perfil de los usuarios |
| `conductores` | Registro de conductores, documentos, selfie de validación y sus viajes |
| `servicios` | Solicitud de moto y taxi, ofertas a conductores cercanos, estados del viaje y pagos |
| `domicilios` | Pedidos a comercios, catálogo y cupones |
| `tiemporeal` | Ubicación GPS y actualizaciones por WebSocket |
| `notificaciones` | Notificaciones push y avisos dentro de la app |
| `administracion` | Panel de administración, operación, comunicados y seguridad |
| `catalogos` | Tablas de referencia que usa el resto del sistema |
| `configuracion` | Configuración de seguridad, manejo de errores y tareas programadas |
| `comun` | Excepciones, roles y utilidades compartidas |

El módulo de encomiendas está documentado en [docs/ENCOMIENDAS.md](docs/ENCOMIENDAS.md).

## Cómo correrlo en local

Requisitos: Java 17 y PostgreSQL. Maven no hace falta porque el repositorio trae `mvnw`.

1. Crea una base de datos vacía en PostgreSQL. Flyway crea las tablas al arrancar.
2. Copia `src/main/resources/application-local.properties.example` como `application-local.properties` en la misma carpeta y llena la conexión a la base de datos y un secreto JWT propio. Ese archivo está en `.gitignore`.
3. Arranca con el perfil local:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Sin cuenta de Twilio, deja `app.sms.consola=true`: el código de verificación sale en la consola.

Datos de ejemplo para probar: `scripts/catalogo_demo.sql` y `scripts/datos_demo.sql`.

Para correr las pruebas:

```bash
./mvnw verify
```

El despliegue en servidor está en [DEPLOY.md](DEPLOY.md).

## Repositorios del proyecto

- Backend: [movify-backend](https://github.com/wilsonsaa03/movify-backend)
- Web: [moviFy-Frontend](https://github.com/wilsonsaa03/moviFy-Frontend)
- App móvil: [movify-movil](https://github.com/wilsonsaa03/movify-movil)

## Tablero de gestión

[Tablero del proyecto en Jira](https://correounivalle-team-uf7r0vnw.atlassian.net/jira/software/projects/MOVIFY/boards/100?sprintStarted=true&sprints=102&atlOrigin=eyJpIjoiNmY5MGU3YzM5Y2Q2NGQ3NWIwNmQ2MjA4NDAwYzhkNzMiLCJwIjoiaiJ9)

## Integrantes

- Wilson Steven Saa Valencia: Product Owner y desarrollador full stack
- Diego Torres Caicedo: Scrum Master y desarrollador frontend
- Brayan Ocoró: líder técnico de backend
