#version 150

// Powdi – chunk batch fragment shader
// Applies texture, basic lighting and fog to batch-rendered chunk geometry.

uniform sampler2D Sampler0;

// Fog color uniform
uniform vec4 FogColor;

in vec2 texCoord;
in vec3 normal;
in float fogFactor;

out vec4 fragColor;

void main() {
    vec4 texColor = texture(Sampler0, texCoord);

    // Discard fully transparent pixels
    if (texColor.a < 0.1) {
        discard;
    }

    // Simple directional lighting: sun from above
    float lightDir = max(dot(normalize(normal), vec3(0.0, 1.0, 0.0)), 0.0);
    float ambient  = 0.4;
    float lighting = ambient + (1.0 - ambient) * lightDir;

    vec4 lit = texColor * lighting;

    // Apply fog
    fragColor = mix(FogColor, lit, fogFactor);
    fragColor.a = texColor.a;
}
