
# Sistema de Verificación Facial Android

## 1. Descripción del proyecto

Este proyecto consiste en el desarrollo de una aplicación móvil Android para realizar procesos de registro y verificación de identidad mediante reconocimiento facial.

La aplicación utiliza técnicas de visión artificial y aprendizaje profundo para obtener características faciales, generar representaciones numéricas (embeddings) y compararlas con los datos registrados previamente.

El sistema está desarrollado en Kotlin y utiliza el modelo MobileFaceNet para la extracción de características faciales.

## 2. Objetivo

Desarrollar una aplicación Android que permita registrar un usuario y verificar su identidad mediante reconocimiento facial, incorporando mecanismos de protección de datos biométricos y validaciones adicionales durante el proceso de autenticación.

## 3. Funcionalidades principales

- Registro de usuario mediante nombre y contraseña.
- Inicio de sesión mediante credenciales.
- Verificación facial utilizando la cámara frontal.
- Registro facial mediante tres posiciones: frontal, izquierda y derecha.
- Extracción de características faciales mediante MobileFaceNet.
- Comparación de embeddings utilizando similitud coseno.
- Validación de movimientos de los ojos mediante un desafío de parpadeo.
- Almacenamiento cifrado de información biométrica.
- Solicitud de consentimiento para el tratamiento de datos biométricos.
- Revocación del consentimiento.
- Cierre de sesión.
- Bloqueo temporal después de tres intentos fallidos de contraseña.

## 4. Tecnologías utilizadas

| Tecnología | Uso |
|---|---|
| Kotlin | Lenguaje principal |
| Android Studio | Entorno de desarrollo |
| CameraX | Acceso a la cámara |
| MediaPipe | Detección y análisis facial |
| TensorFlow Lite | Ejecución del modelo de reconocimiento |
| MobileFaceNet | Extracción de características faciales |
| Android Keystore | Protección de claves criptográficas |
| AES/GCM | Cifrado de información biométrica |
| JUnit | Pruebas unitarias |

## 5. Funcionamiento general

El funcionamiento de la aplicación se divide en las siguientes etapas:

1. **Registro del usuario:** se almacenan las credenciales del usuario.
2. **Registro facial:** se captura el rostro en tres posiciones diferentes.
3. **Procesamiento facial:** se detecta y procesa el rostro para obtener su embedding.
4. **Almacenamiento:** los embeddings se guardan utilizando cifrado AES/GCM.
5. **Verificación:** se capturan nuevamente las tres posiciones y se comparan con los embeddings registrados.
6. **Validación:** se calcula la similitud coseno y se verifica que los resultados superen el umbral establecido.
7. **Autenticación:** si las validaciones se cumplen, se permite el acceso.

## 6. Modelo de reconocimiento facial

El proyecto utiliza MobileFaceNet, una arquitectura de red neuronal diseñada para realizar reconocimiento facial de manera eficiente en dispositivos móviles.

El modelo genera representaciones numéricas del rostro que permiten realizar comparaciones mediante similitud coseno.

El umbral de similitud utilizado actualmente en la aplicación es de 0.65. Este valor es experimental y requiere calibración mediante pruebas adicionales.

## 7. Seguridad y protección de datos

La aplicación incorpora diferentes mecanismos de protección:

- Cifrado AES/GCM para los datos biométricos.
- Uso de Android Keystore para gestionar la clave criptográfica.
- Hash SHA-256 con sal aleatoria para las contraseñas.
- Solicitud de consentimiento para el tratamiento de información biométrica.
- Opción para revocar el consentimiento.
- Eliminación de la información facial registrada al crear una nueva cuenta.

## 8. Requisitos

Para abrir y ejecutar el proyecto se necesita:

- Android Studio.
- JDK compatible con la configuración de Gradle del proyecto.
- Android SDK correspondiente a la configuración del proyecto.
- Un dispositivo Android o emulador compatible.
- Permisos de acceso a la cámara.

## 9. Instalación y ejecución

1. Clonar el repositorio:

   ```bash
   git clone https://github.com/Jashii-io/ProyectoFinalVerificacionFacial.git
   ```

2. Abrir el proyecto desde Android Studio.

3. Esperar a que finalice la sincronización de Gradle.

4. Conectar un dispositivo Android o iniciar un emulador compatible.

5. Ejecutar la aplicación desde Android Studio.

## 10. Estructura del proyecto

La estructura principal del proyecto es:

```text
ProyectoFinalVerificacionFacial/
│
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/
│       │   │   └── com/example/proyectofinal10/
│       │   ├── assets/
│       │   └── res/
│       │
│       └── test/
│           └── java/
│
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts
└── README.md
```

## 11. Pruebas unitarias

Se implementarán pruebas unitarias utilizando JUnit para verificar el funcionamiento de las clases principales de la lógica de reconocimiento facial.

Las pruebas contemplarán:

- Normalización de vectores y cálculo de similitud coseno.
- Validación de los resultados de verificación facial.
- Conversión y procesamiento de embeddings almacenados.

Los resultados de las pruebas se documentarán una vez implementadas y ejecutadas.

## 12. Referencias bibliográficas

Chen, S., Liu, Y., Gao, X., & Han, Z. (2018). *MobileFaceNets: Efficient CNNs for accurate real-time face verification on mobile devices*. arXiv. https://arxiv.org/abs/1804.07573

Deng, J., Guo, J., Xue, N., & Zafeiriou, S. (2019). ArcFace: Additive angular margin loss for deep face recognition. *Proceedings of the IEEE/CVF Conference on Computer Vision and Pattern Recognition*, 4690–4699. https://doi.org/10.1109/CVPR.2019.00482
