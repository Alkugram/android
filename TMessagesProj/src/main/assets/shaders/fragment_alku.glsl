precision highp float;

// AlkuGram: the logo as a 3D coin (Premium star/coin engine). Model 0 is the rim, model 1 the face,
// which gets the logo texture through a planar projection so it does not depend on the mesh UVs.

uniform sampler2D u_Texture;
uniform sampler2D u_NormalMap;
uniform bool night;
uniform float time;
uniform mat4 world;
uniform int modelIndex;

varying vec3 vNormal;
varying vec2 vUV;
varying vec3 modelViewVertex;

const vec2 faceCenter = vec2(-0.34, -0.6);
const float faceRadius = 25.3;
const float faceMiddleZ = -1.12;

void main() {
    vec3 pos = modelViewVertex / 100.0 + .5;
    vec3 norm = normalize(vec3(world * vec4(vNormal, 0.0)));

    vec3 baseColor;
    float specScale;
    if (modelIndex == 1) {
        vec2 p = (modelViewVertex.xy - faceCenter) / (2.0 * faceRadius);
        if (modelViewVertex.z < faceMiddleZ) {
            p.x = -p.x;
        }
        vec2 uv = vec2(0.5 + p.x, 0.5 - p.y);
        vec4 logo = texture2D(u_Texture, clamp(uv, 0.0, 1.0));
        vec3 fallback = mix(vec3(0.345, 0.745, 1.0), vec3(0.094, 0.361, 0.839), clamp((uv.x + uv.y) * 0.5, 0.0, 1.0));
        baseColor = mix(fallback, logo.rgb, logo.a);
        specScale = .35;
    } else {
        float diagonal = clamp((vUV.x + vUV.y) * 0.5, 0.0, 1.0);
        baseColor = mix(vec3(0.62, 0.86, 1.0), vec3(0.16, 0.46, 0.93), diagonal);
        specScale = 1.0;
    }
    if (night) {
        baseColor = mix(baseColor, vec3(.0), .04);
    }

    vec3 flecksLightPos = vec3(.5, .5, .5);
    vec3 flecksLightDir = normalize(flecksLightPos - pos);
    vec3 flecksReflectDir = reflect(-flecksLightDir, norm);
    float flecksSpec = pow(max(dot(normalize(vec3(0.0) - pos), flecksReflectDir), 0.0), 8.0);
    vec3 flecksNormal = normalize(texture2D(u_NormalMap, (vUV * 1.3 + vec2(.02, .06) * time) * 2.0).xyz * 2.0 - 1.0);
    norm += flecksSpec * flecksNormal * (modelIndex == 1 ? .15 : 1.0);
    norm = normalize(norm);

    vec3 lightPos = vec3(-3., -3., 20.);
    vec3 lightDir = normalize(lightPos - pos);
    float diffuse = max(dot(norm, lightDir), 0.0);

    float spec = 0.0;
    lightPos = vec3(-3., -3., .5);
    spec += 2.0 * pow(max(dot(normalize(vec3(0.0) - pos), reflect(-normalize(lightPos - pos), norm)), 0.0), 2.0);
    lightPos = vec3(-3., .5, 30.);
    spec += 0.5 * pow(max(dot(normalize(vec3(0.0) - pos), reflect(-normalize(lightPos - pos), norm)), 0.0), 32.0);
    spec *= specScale * .5;

    vec3 color = baseColor;
    color *= .94 + .18 * diffuse;
    color = mix(color, vec3(1.0), clamp(spec, 0.0, .6));

    gl_FragColor = vec4(color, 1.0);
}
