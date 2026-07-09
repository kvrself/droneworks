#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 OutSize;
uniform float PixelSize;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    // Quantise UVs into PixelSize-wide blocks -> lower effective resolution, but each block keeps its crisp true
    // colour (no colour banding) so the feed reads as sharp-but-low-res rather than muddy.
    vec2 blocks = max(OutSize / PixelSize, vec2(1.0));
    vec2 uv = (floor(texCoord * blocks) + 0.5) / blocks;
    fragColor = vec4(texture(DiffuseSampler, uv).rgb, 1.0);
}
