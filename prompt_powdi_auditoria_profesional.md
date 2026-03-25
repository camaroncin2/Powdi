# Prompt de Auditoría Profesional y Profiling Avanzado para el Mod "powdi"

## Objetivo

Realizar una auditoría completa del mod "powdi" para validar que la
carga computacional se traslada correctamente a la GPU, detectar cuellos
de botella y generar recomendaciones automáticas de optimización basadas
en los logs.

------------------------------------------------------------------------

## 1. Instrumentación Avanzada (OBLIGATORIO)

Implementar un sistema de profiling que registre:

-   Tiempo CPU por tick
-   Tiempo GPU por frame
-   Tiempo de renderizado
-   Tiempo de ejecución de shaders
-   Transferencias CPU ↔ GPU
-   Frame time detallado

Cada medición debe incluir: - Timestamp - Identificador de módulo
(powdi) - Duración (ms) - Contexto (frame, tick, evento)

------------------------------------------------------------------------

## 2. Sistema de Logging Inteligente

### Requisitos:

-   Modo DEBUG configurable
-   Logs estructurados (formato tipo JSON recomendado)
-   Separación por categorías:
    -   CPU
    -   GPU
    -   RENDER
    -   TRANSFER
    -   MEMORY
    -   WARNING
    -   BOTTLENECK

Ejemplo de log esperado: { "mod": "powdi", "type": "GPU", "action":
"buffer_upload", "time_ms": 2.4, "size_kb": 512, "frame": 120 }

------------------------------------------------------------------------

## 3. Detección Automática de Problemas

El sistema debe analizar logs y detectar:

### CPU Bound:

-   Si CPU \> 70% del tiempo total → Sugerencia: mover lógica a GPU o
    paralelizar

### GPU Infrautilizada:

-   GPU \< 40% uso → Sugerencia: aumentar carga paralela o revisar
    shaders

### Transferencias excesivas:

-   Muchas operaciones CPU → GPU por frame → Sugerencia: usar buffers
    persistentes

### Frame inconsistente:

-   Variación alta en frame time → Sugerencia: revisar sincronización y
    batching

------------------------------------------------------------------------

## 4. Análisis de Transferencias (CRÍTICO)

Registrar: - Frecuencia de subida de datos - Tamaño de buffers -
Repetición innecesaria de datos

Detectar automáticamente: - Subidas redundantes - Lecturas desde GPU
(penalización alta)

------------------------------------------------------------------------

## 5. Análisis de Renderizado

Medir: - Tiempo total de render - Tiempo por shader - Número de draw
calls

Detectar: - Exceso de draw calls - Shaders lentos - Cuellos en pipeline
gráfico

------------------------------------------------------------------------

## 6. Sistema de Alertas

Generar logs de advertencia automáticos cuando:

-   Frame time \> 16ms (menos de 60 FPS)
-   Transferencias \> límite definido
-   CPU o GPU saturadas
-   Uso de memoria anormal

Formato: \[WARNING\]\[powdi\] Descripción + posible causa +
recomendación

------------------------------------------------------------------------

## 7. Comparativa Automática

El sistema debe permitir comparar:

### Sin powdi vs Con powdi

Comparar: - FPS promedio - Frame time - Uso CPU - Uso GPU

Generar resumen automático: - Mejora real (%) - Empeoramiento (si
ocurre)

------------------------------------------------------------------------

## 8. Generación de Reporte Final

El sistema debe generar un resumen como:

### Resultado:

-   ¿powdi mejora el rendimiento? (Sí/No)
-   ¿Está limitado por CPU o GPU?
-   ¿Hay overhead por transferencias?

### Recomendaciones automáticas:

-   Optimizar buffers
-   Reducir transferencias
-   Mejorar paralelismo
-   Ajustar shaders

------------------------------------------------------------------------

## 9. Optimización Esperada

El mod powdi debe: - Reducir carga en CPU - Aprovechar paralelismo de
GPU - Minimizar transferencias - Mantener estabilidad en frame time

------------------------------------------------------------------------

## 10. Nivel Profesional (EXTRA)

Opcional pero recomendado: - Exportar logs a archivo separado
(powdi.log) - Generar gráficos de rendimiento - Integrar overlay en
juego con métricas en tiempo real

------------------------------------------------------------------------

## Resultado esperado

Un sistema que no solo registre datos, sino que: - Analice
automáticamente el rendimiento del mod powdi - Detecte problemas -
Sugiera mejoras concretas

## Objetivo
Realizar una auditoría completa del mod "powdi" para validar que la carga computacional se traslada correctamente a la GPU, detectar cuellos de botella, validar el uso correcto del paralelismo GPU y generar recomendaciones automáticas de optimización.

---

## 1. Verificación de Arquitectura CPU vs GPU (CRÍTICO)

El sistema debe comprobar que la GPU se está utilizando correctamente bajo el modelo de paralelismo masivo:

### Validar:
- Que las tareas enviadas a GPU sean altamente paralelizables
- Que múltiples datos se procesen con la misma instrucción (modelo SIMD)
- Que NO se esté usando la GPU como si fuera CPU

### Detectar problemas:
- Uso excesivo de condicionales (if/else) en shaders o procesos GPU
- Divergencia de ejecución en grupos de hilos (warps/wavefronts)
- Procesos pequeños o poco paralelos enviados a GPU
- Bajo aprovechamiento de hilos GPU

### Generar alertas:
[WARNING][powdi] Uso ineficiente de GPU: posible divergencia o baja paralelización

---

## 2. Instrumentación Avanzada (OBLIGATORIO)

Registrar:

- Tiempo CPU por tick
- Tiempo GPU por frame
- Tiempo de renderizado
- Tiempo de ejecución de shaders
- Transferencias CPU ↔ GPU
- Frame time detallado

Cada medición debe incluir:
- Timestamp
- Identificador de módulo (powdi)
- Duración (ms)
- Contexto (frame, tick, evento)

---

## 3. Sistema de Logging Inteligente

### Requisitos:
- Modo DEBUG configurable
- Logs estructurados (formato JSON recomendado)
- Categorías:
  - CPU
  - GPU
  - RENDER
  - TRANSFER
  - MEMORY
  - WARNING
  - BOTTLENECK
  - PARALLELISM

### Ejemplo:
```json
{
  "mod": "powdi",
  "type": "GPU",
  "action": "shader_execution",
  "threads": 1024,
  "time_ms": 1.8,
  "frame": 220
}