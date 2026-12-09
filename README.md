# JARVIS Android — prototipo 0.1

Asistente local básico diseñado para ser invocado mediante el gesto **Asistente de voz** de unos Redmi Buds 8 Pro.

## Qué hace

- Se registra como candidato a asistente digital de Android.
- Al invocarlo, abre JARVIS y comienza a escuchar.
- Reconoce voz en español de Chile y responde mediante Text-to-Speech.
- Incluye órdenes para consultar la hora y la batería, abrir la cámara o abrir Ajustes.
- No utiliza claves ni servicios de IA pagados.

## Abrir y ejecutar

1. Abre la carpeta `JarvisAndroid` con Android Studio.
2. Espera la sincronización de Gradle. Si Android Studio propone instalar Android SDK 35, acepta.
3. Conecta el teléfono con depuración USB o genera un APK desde **Build > Build APK(s)**.
4. Instala y abre JARVIS una vez.
5. Concede el permiso del micrófono cuando lo solicite.

## Elegir JARVIS como asistente

En HyperOS, busca **Aplicación de asistente digital** dentro de Ajustes y selecciona **JARVIS**. La ruta puede aparecer como:

`Ajustes > Aplicaciones > Gestionar aplicaciones > Aplicaciones predeterminadas > Asistencia y entrada de voz`

En Xiaomi Earbuds, asigna **Asistente de voz** a la pulsación prolongada disponible. Al mantener pulsado el audífono, Android debería invocar JARVIS.

## Probar antes de usar los audífonos

Abre la app y pulsa **HABLAR**. Prueba estas frases:

- `¿Qué hora es?`
- `¿Cuánta batería queda?`
- `Abre la cámara`
- `Abre ajustes`

## Observaciones

- Algunos dispositivos Xiaomi pueden impedir cambiar el asistente o cerrar la app por ahorro de batería. Si ocurre, configura JARVIS como **Sin restricciones** en batería y permite el inicio automático.
- La primera versión usa el cuadro de reconocimiento de voz del sistema. Una versión posterior puede escuchar en una interfaz propia y conectarse a una IA.
- La activación exacta por los audífonos depende de que el gesto esté configurado como **Asistente de voz**, no como cambio de cancelación de ruido.
