#version 150

// Powdi – chunk batch vertex shader
// Transforms vertices for batch-rendered chunk geometry.

in vec3 Position;
in vec2 UV0;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 texCoord;
out vec3 normal;
out float fogFactor;

// Fog uniforms (compatible with Minecraft's vanilla fog setup)
uniform float FogStart;
uniform float FogEnd;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position  = ProjMat * viewPos;

    texCoord = UV0;
    normal   = normalize(mat3(ModelViewMat) * Normal);

    // Linear fog
    float dist = length(viewPos.xyz);
    fogFactor  = clamp((FogEnd - dist) / (FogEnd - FogStart), 0.0, 1.0);
}
