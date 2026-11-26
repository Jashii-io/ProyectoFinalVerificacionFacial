
# Proyecto Final - Sistema de Verificación Facial

## Descripción del proyecto

Aplicación móvil Android desarrollada en Kotlin que implementa un sistema de registro, autenticación y verificación de identidad mediante reconocimiento facial.

El sistema utiliza modelos de aprendizaje profundo para obtener características faciales y comparar los rostros capturados con los embeddings almacenados durante el registro del usuario.

## Objetivo

Desarrollar una aplicación móvil que permita realizar la verificación de identidad mediante reconocimiento facial, integrando mecanismos de autenticación, almacenamiento seguro de información biométrica y pruebas de funcionamiento.

## Funcionalidades principales

- Registro de usuario mediante nombre y contraseña.
- Registro facial mediante tres posiciones del rostro: frontal, izquierda y derecha.
- Extracción de características faciales mediante MobileFaceNet.
- Comparación de embeddings utilizando similitud coseno.
- Verificación de identidad mediante un umbral de similitud.
- Autenticación mediante contraseña y reconocimiento facial.
- Almacenamiento cifrado de información biométrica.
- Protección de contraseñas mediante hash SHA-256 y salt aleatorio.
- Bloqueo temporal después de tres intentos fallidos de contraseña.
- Verificación básica de actividad mediante un desafío aleatorio de parpadeo.
- Cierre de sesión.
- Gestión del consentimiento para el uso de información biométrica.

## Tecnologías utilizadas

| Tecnología | Uso |
|---|---|
| Kotlin | Lenguaje principal |
| Android Studio | Entorno de desarrollo |
| XML | Diseño de interfaces |
| CameraX | Acceso a la cámara |
| MediaPipe Face Landmarker | Detección de rostros |
| TensorFlow Lite | Ejecución del modelo de reconocimiento facial |
| MobileFaceNet | Extracción de características faciales |
| Android Keystore | Gestión de claves criptográficas |
| AES/GCM | Cifrado de información biométrica |
| SHA-256 | Hash de contraseñas |
| JUnit | Pruebas unitarias |
| Git y GitHub | Control de versiones |

## Funcionamiento del sistema

### 1. Registro del usuario

El usuario ingresa un nombre y una contraseña. Posteriormente, la aplicación solicita capturar el rostro en tres posiciones:

- Frontal.
- Giro hacia la izquierda.
- Giro hacia la derecha.

### 2. Procesamiento facial

La aplicación utiliza MediaPipe Face Landmarker para detectar el rostro y MobileFaceNet para generar los embeddings faciales.

Los embeddings representan características numéricas del rostro y permiten realizar comparaciones entre diferentes capturas.

### 3. Almacenamiento seguro

Los embeddings se almacenan cifrados utilizando AES/GCM y una clave gestionada mediante Android Keystore.

La contraseña se procesa utilizando SHA-256 junto con un salt aleatorio.

### 4. Verificación de identidad

Durante el inicio de sesión, la aplicación compara los embeddings obtenidos con los almacenados durante el registro.

Se utiliza la similitud coseno para determinar el grado de semejanza entre los vectores.

La verificación requiere que las tres comparaciones faciales alcancen el umbral establecido en el proyecto.

### 5. Prueba básica de actividad

La aplicación utiliza un desafío aleatorio de parpadeo como mecanismo básico de comprobación de actividad facial.

Este mecanismo es experimental y no constituye una protección completa contra ataques de suplantación.

## Modelo de reconocimiento facial

Se utiliza MobileFaceNet, una arquitectura de red neuronal diseñada para realizar reconocimiento facial en dispositivos móviles.

**Referencia:**

Chen, S., Liu, Y., Gao, X., & Han, Z. (2018). MobileFaceNets: Efficient CNNs for accurate real-time face verification on mobile devices. arXiv. https://arxiv.org/abs/1804.07573

También se toma como referencia el trabajo de ArcFace para el contexto teórico de reconocimiento facial:

Deng, J., Guo, J., Xue, N., & Zafeiriou, A. (2019). ArcFace: Additive angular margin loss for deep face recognition. Proceedings of the IEEE/CVF Conference on Computer Vision and Pattern Recognition, 4690–4699. https://doi.org/10.1109/CVPR.2019.00482

## Seguridad y privacidad

El proyecto incorpora mecanismos de protección para la información del usuario:

- Cifrado AES/GCM para los embeddings faciales.
- Gestión de claves mediante Android Keystore.
- Hash SHA-256 y salt aleatorio para las contraseñas.
- Control de intentos fallidos de autenticación.
- Gestión del consentimiento para el tratamiento de información biométrica.
- Eliminación de la sesión al cerrar sesión.

Estas medidas corresponden a una implementación académica y no representan una certificación de seguridad para uso comercial o producción.

## Pruebas unitarias

Se implementaron pruebas unitarias utilizando JUnit para verificar el funcionamiento de tres clases principales del dominio.

### 1. FaceVectorUtils

Se realizaron tres pruebas:

- Verificación de la normalización de vectores.
- Cálculo de similitud coseno entre vectores.
- Validación de vectores con magnitud cero.

### 2. FaceVerification

Se realizaron tres pruebas:

- Verificación cuando las tres similitudes superan el umbral.
- Rechazo cuando una similitud no alcanza el umbral.
- Validación de la cantidad de similitudes recibidas.

### 3. FaceEmbeddingParser

Se realizaron tres pruebas:

- Serialización y recuperación de los tres embeddings.
- Validación de la cantidad de embeddings al serializar.
- Validación de datos incorrectos al interpretar los embeddings.

**Resultado:** 9 pruebas unitarias ejecutadas exitosamente, distribuidas en tres clases, con tres pruebas por cada clase.

### Ubicación de las pruebas

Las pruebas se encuentran en:

`app/src/test/java/com/example/proyectofinal10/`

Archivos:

- `FaceVectorUtilsTest.kt`
- `FaceVerificationTest.kt`
- `FaceEmbeddingParserTest.kt`


## Requisitos para ejecutar el proyecto

- Android Studio.
- SDK de Android compatible con la configuración del proyecto.
- Dispositivo Android o emulador con cámara.
- Permisos de acceso a la cámara.
- Archivos del modelo necesarios para el reconocimiento facial.

## Instalación

1. Clonar el repositorio:

   `git clone https://github.com/Jashii-io/ProyectoFinalVerificacionFacial.git`

2. Abrir el proyecto desde Android Studio.

3. Esperar a que Gradle sincronice las dependencias.

4. Conectar un dispositivo Android o iniciar un emulador compatible.

5. Ejecutar la aplicación desde Android Studio.

## Estructura general del proyecto

```text
ProyectoFinalVerificacionFacial/
│
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/
│       │   │   └── com/example/proyectofinal10/
│       │   │       ├── MainActivity.kt
│       │   │       ├── FaceVectorUtils.kt
│       │   │       ├── FaceVerification.kt
│       │   │       ├── FaceEmbeddingParser.kt
│       │   │       └── ...
│       │   │
│       │   ├── assets/
│       │   │   ├── mobilefaceNet.tflite
│       │   │   └── face_landmarker.task
│       │   │
│       │   └── res/
│       │
│       └── test/
│           └── java/
│               └── com/example/proyectofinal10/
│                   ├── FaceVectorUtilsTest.kt
│                   ├── FaceVerificationTest.kt
│                   └── FaceEmbeddingParserTest.kt
│
├── README.md
└── ...
```

## Limitaciones

- El umbral de similitud utilizado es provisional y requiere calibración con un conjunto de datos más amplio.
- Las pruebas realizadas corresponden a una implementación académica y no garantizan seguridad biométrica de nivel comercial.
- El desafío de parpadeo es una comprobación básica y no representa un sistema robusto de detección de suplantación.

## Autor

Henrique Antonio Vasquez Valencia

## Repositorio

https://github.com/Jashii-io/ProyectoFinalVerificacionFacial
