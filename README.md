# Powdi

> **GPU-accelerated rendering optimization mod for Minecraft 1.20.x**  
> Inspired by Nvidium — moves rendering work from CPU to GPU for a significant FPS boost.

---

## Español

### Descripción

**Powdi** es un mod de optimización de renderizado para Minecraft 1.20.x (compatible con 1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4) basado en **Fabric**. Su objetivo es trasladar la mayor cantidad posible de trabajo de renderizado del **CPU al GPU**, de manera similar al mod Nvidium.

### Características principales

- 🚀 **GPU Batch Rendering** — Agrupa múltiples draw calls en uno solo usando VBOs/VAOs para reducir el overhead del CPU.
- 🎯 **Frustum Culling mejorado** — No renderiza chunks que están fuera del campo de visión de la cámara.
- 📉 **Reducción de Draw Calls** — Usa indirect rendering (OpenGL 4.3+) cuando la GPU lo soporta para minimizar las instrucciones CPU→GPU.
- 🧠 **LOD por distancia** — Reduce la complejidad de geometría en chunks lejanos.
- 🔍 **Detección de GPU** — Detecta automáticamente las capacidades de tu GPU (vendor, versión OpenGL, soporte de instancing/indirect rendering).
- 💾 **Buffer Pool** — Reutiliza memoria GPU en lugar de allocar/liberar cada frame.
- 📦 **Priorización de carga de chunks** — Usa la posición de cámara, frustum y dirección de vista para construir primero los chunks visibles y cercanos, reduciendo el pop-in.
- 👾 **Optimización de entidades** — Culling por frustum y distancia para entidades: entidades fuera de cámara o pequeñas lejanas no se renderizan, ahorrando CPU y GPU.
- ⚙️ **Configuración flexible** — Todas las optimizaciones se pueden habilitar/deshabilitar individualmente via `config/powdi.json`.
- 🔄 **Fallback automático** — Si algo falla, el mod vuelve al renderer vanilla sin crashear el juego.

> **Nota:** Todas las optimizaciones originales (GPU batching, frustum culling de chunks, LOD, indirect rendering, buffer pooling) se mantienen intactas. Las nuevas funciones (priorización de carga de chunks y optimización de entidades) son adiciones que se ejecutan junto a las existentes sin modificarlas.

### Requisitos

| Componente | Versión mínima |
|------------|---------------|
| Minecraft  | 1.20 – 1.20.4 |
| Java       | 17+           |
| Fabric Loader | 0.14.21+   |
| Fabric API | 0.87.0+1.20.1 |

### Instalación

1. Instala [Fabric Loader](https://fabricmc.net/use/) para Minecraft 1.20.x.
2. Descarga [Fabric API](https://modrinth.com/mod/fabric-api) compatible con tu versión.
3. Coloca el archivo `.jar` de Powdi en la carpeta `mods/`.
4. ¡Listo! Inicia el juego.

### Configuración

Al ejecutar el mod por primera vez se genera `config/powdi.json` con los valores por defecto:

```json
{
  "enableGpuBatching": true,
  "enableChunkOptimization": true,
  "enableEntityOptimization": true,
  "enableDrawCallReduction": true,
  "maxBatchSize": 4096,
  "renderDistanceOptimization": true,
  "gpuMemoryLimit": 512
}
```

| Opción | Tipo | Default | Descripción |
|--------|------|---------|-------------|
| `enableGpuBatching` | boolean | `true` | Agrupa draw calls similares en batches |
| `enableChunkOptimization` | boolean | `true` | Activa frustum culling, LOD y priorización de carga de chunks |
| `enableEntityOptimization` | boolean | `true` | Activa culling de entidades por frustum y distancia |
| `enableDrawCallReduction` | boolean | `true` | Usa indirect rendering cuando esté disponible |
| `maxBatchSize` | int | `4096` | Máximo de draw calls por batch |
| `renderDistanceOptimization` | boolean | `true` | Optimiza chunks por distancia |
| `gpuMemoryLimit` | int (MB) | `512` | Límite de memoria GPU a usar |

### Compatibilidad

| Mod | Estado |
|-----|--------|
| Sodium | ✅ Compatible |
| Iris Shaders | ✅ Compatible |
| Lithium | ✅ Compatible |
| Indium | ✅ Compatible |
| OptiFine | ❌ No compatible (usa su propio renderer) |

### Compilar desde el código fuente

```bash
git clone https://github.com/camaroncin2/Powdi.git
cd Powdi
./gradlew build
```

El JAR resultante estará en `build/libs/`.

---

## English

### Description

**Powdi** is a rendering optimization mod for Minecraft 1.20.x (1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4) built on **Fabric**. It offloads as much rendering work as possible from the **CPU to the GPU**, similar to the Nvidium mod.

### Key Features

- 🚀 **GPU Batch Rendering** — Groups multiple draw calls into one using VBOs/VAOs to reduce CPU overhead.
- 🎯 **Enhanced Frustum Culling** — Skips rendering chunks outside the camera's field of view.
- 📉 **Draw Call Reduction** — Uses indirect rendering (OpenGL 4.3+) when supported to minimize CPU→GPU instructions.
- 🧠 **Distance-based LOD** — Reduces geometry complexity for distant chunks.
- 🔍 **GPU Detection** — Automatically detects GPU capabilities (vendor, OpenGL version, instancing/indirect rendering support).
- 💾 **Buffer Pool** — Reuses GPU memory instead of allocating/freeing every frame.
- 📦 **Chunk Load Prioritization** — Uses camera position, frustum, and look direction to build visible nearby chunks first, reducing pop-in.
- 👾 **Entity Optimization** — Frustum and distance-based culling for entities: off-screen or distant small entities are skipped, saving CPU and GPU work.
- ⚙️ **Flexible Configuration** — All optimizations can be individually toggled via `config/powdi.json`.
- 🔄 **Auto-Fallback** — If anything fails, the mod gracefully falls back to the vanilla renderer.

> **Note:** All original optimizations (GPU batching, chunk frustum culling, LOD, indirect rendering, buffer pooling) remain fully intact. The new features (chunk load prioritization and entity optimization) are additions that run alongside the existing systems without modifying them.

### Requirements

| Component | Minimum Version |
|-----------|----------------|
| Minecraft | 1.20 – 1.20.4  |
| Java      | 17+            |
| Fabric Loader | 0.14.21+   |
| Fabric API | 0.87.0+1.20.1 |

### Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.20.x.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) compatible with your version.
3. Place the Powdi `.jar` file in the `mods/` folder.
4. Launch the game!

### Configuration

On first run, `config/powdi.json` is created with default values:

```json
{
  "enableGpuBatching": true,
  "enableChunkOptimization": true,
  "enableEntityOptimization": true,
  "enableDrawCallReduction": true,
  "maxBatchSize": 4096,
  "renderDistanceOptimization": true,
  "gpuMemoryLimit": 512
}
```

| Option | Type | Default | Description |
|--------|------|---------|-------------|
| `enableGpuBatching` | boolean | `true` | Groups similar draw calls into batches |
| `enableChunkOptimization` | boolean | `true` | Enables frustum culling, LOD, and chunk load prioritization |
| `enableEntityOptimization` | boolean | `true` | Enables frustum and distance-based entity culling |
| `enableDrawCallReduction` | boolean | `true` | Uses indirect rendering when available |
| `maxBatchSize` | int | `4096` | Maximum draw calls per batch |
| `renderDistanceOptimization` | boolean | `true` | Optimizes chunks by distance |
| `gpuMemoryLimit` | int (MB) | `512` | GPU memory budget |

### Expected Performance Improvement

| Scenario | CPU savings | FPS gain |
|----------|-------------|----------|
| High render distance (32+ chunks) | ~20-35% | ~15-25% |
| Dense world (many block entities) | ~15-25% | ~10-20% |
| Dense world (many entities) | ~15-30% | ~10-25% |
| Typical gameplay | ~10-20% | ~8-15% |

> ⚠️ Results depend heavily on GPU, CPU, and the scene being rendered.

### Compatibility

| Mod | Status |
|-----|--------|
| Sodium | ✅ Compatible |
| Iris Shaders | ✅ Compatible |
| Lithium | ✅ Compatible |
| Indium | ✅ Compatible |
| OptiFine | ❌ Not compatible (uses its own renderer) |

### Building from Source

```bash
git clone https://github.com/camaroncin2/Powdi.git
cd Powdi
./gradlew build
```

The output JAR will be in `build/libs/`.

---

## License

MIT — see [LICENSE](LICENSE) for details.

---

## Changelog / Registro de cambios

### v1.0.0 — Optimización de carga de chunks y entidades / Chunk loading & entity optimization

**Todas las optimizaciones originales se mantienen intactas.** Los archivos centrales del sistema de optimización no fueron modificados:

| Archivo original | Estado |
|-----------------|--------|
| `ChunkRenderOptimizer.java` (frustum culling, LOD, occlusion) | ✅ Sin cambios |
| `GpuBatchRenderer.java` (GPU batch rendering con VAO/VBO) | ✅ Sin cambios |
| `DrawCallReducer.java` (indirect rendering GL 4.3+) | ✅ Sin cambios |
| `GpuCapabilities.java` (detección de GPU) | ✅ Sin cambios |
| `GpuMemoryManager.java` (buffer pooling) | ✅ Sin cambios |
| `ShaderHelper.java` (compilación de shaders) | ✅ Sin cambios |
| `WorldRendererMixin.java` (frame boundaries) | ✅ Sin cambios |
| `PowdiClientMod.java` (inicialización cliente) | ✅ Sin cambios |
| Shaders (`chunk_batch.vsh`, `.fsh`, `.json`) | ✅ Sin cambios |

**Nuevas adiciones:**

- `ChunkLoadOptimizer.java` — Priorización GPU de carga/build de chunks basada en posición de cámara, frustum y dirección de vista.
- `EntityRenderOptimizer.java` — Culling de entidades por frustum y por distancia según volumen.
- `EntityRendererMixin.java` — Mixin en `EntityRenderDispatcher` para cancelar render de entidades culled.

**Archivos extendidos (sin eliminar funcionalidad existente):**

- `RenderPipelineManager.java` — Coordina los nuevos optimizadores junto a los existentes.
- `ChunkBuilderMixin.java` — Conecta `ChunkLoadOptimizer` al builder de chunks.
- `PowdiConfig.java` — Añadido `enableEntityOptimization`.
- `powdi.mixins.json` — Registrado `EntityRendererMixin`.
