$input v_color0, v_color1, v_fog, v_refl, v_texcoord0, v_lightmapUV, v_position, v_extra, v_wpos, v_cpos, v_shadowData

#include <bgfx_shader.sh>
#include <newb/main.sh>

SAMPLER2D_AUTOREG(s_MatTexture);
SAMPLER2D_AUTOREG(s_SeasonsTexture);
SAMPLER2D_AUTOREG(s_LightMapTexture);
SAMPLER2D_AUTOREG(s_caustic);
SAMPLER2D_AUTOREG(s_WaterNormal);
SAMPLER2D_AUTOREG(s_CloudNoise);

uniform vec4 TimeOfDay;
uniform vec4 FogColor;
uniform vec4 FogAndDistanceControl;
uniform vec4 ViewPositionAndTime;
uniform vec4 CameraPosition;

#ifndef NL_CAUSTIC_FPS
  #define NL_CAUSTIC_FPS 4.0
#endif

float nlCausticFlip(vec2 uv, highp float t) {
  float ft = t*NL_CAUSTIC_FPS;
  float f0 = mod(floor(ft), 32.0);
  float f1 = mod(f0 + 1.0, 32.0);
  vec2 u = vec2(uv.x, (uv.y*128.0 + 1.0)/4160.0);
  float a = texture2DLod(s_caustic, u + vec2(0.0, f0*130.0/4160.0), 0.0).r;
  float b = texture2DLod(s_caustic, u + vec2(0.0, f1*130.0/4160.0), 0.0).r;
  return mix(a, b, fract(ft));
}

void main() {
  #if defined(DEPTH_ONLY_OPAQUE) || defined(DEPTH_ONLY) || defined(INSTANCING)
    gl_FragColor = vec4(1.0,1.0,1.0,1.0);
    return;
  #endif

  vec4 diffuse = texture2D(s_MatTexture, v_texcoord0);
  vec4 color = v_color0;

    #ifdef ALPHA_TEST
    if (diffuse.a < 0.6) {
      discard;
    }
  #endif

nl_environment env = nlDetectEnvironment(TimeOfDay.x,FogColor.rgb,FogAndDistanceControl.xyz);

bool blockUnderWater = !env.end &&
  v_lightmapUV.y < 0.9 &&
  abs((2.0 * v_position.y - 15.0) / 16.0 - v_lightmapUV.y) < 0.00002;

if (env.underwater || blockUnderWater) {
    diffuse.rgb *= vec3(0.0, 0.3, 0.5) * 2.7;
}

  float sideshadow = smoothstep(0.64, 0.62, v_color1.g) * max(v_lightmapUV.x, v_lightmapUV.y);
  diffuse.rgb *= 1.0-0.25*sideshadow;

  #if defined(SEASONS) && (defined(OPAQUE) || defined(ALPHA_TEST))
    diffuse.rgb *= mix(vec3(1.0,1.0,1.0), texture2D(s_SeasonsTexture, v_color1.xy).rgb * 2.0, v_color1.z);
  #endif

  vec3 glow = vec3(0.0,0.0,0.0);
if (v_extra.b < 0.9) {
  glow = nlGlow(s_MatTexture, v_texcoord0, v_extra.a);
}

  diffuse.rgb *= diffuse.rgb;

  #if defined(TRANSPARENT) && !(defined(SEASONS) || defined(RENDER_AS_BILLBOARDS))
    if (v_extra.b > 0.9) {
      diffuse.rgb = vec3_splat(1.0 - NL_WATER_TEX_OPACITY*(1.0 - diffuse.b*1.8));
      diffuse.a = color.a;
    }
  #else
    diffuse.a = 1.0;
  #endif

  diffuse.rgb *= color.rgb;

  #ifdef NL_CLOUD_SHADOWS
    if (v_color1.w > 0.01 && v_lightmapUV.y > 0.7) {
      highp vec2 csp = (v_position.xz + CameraPosition.xz) * NL_CLOUD_SHADOW_SCALE + ViewPositionAndTime.w * NL_CLOUD_SHADOW_SPEED;
      float cs = smoothstep(0.55, 0.75, texture2DLod(s_CloudNoise, vec2(csp.x*0.5, csp.y*0.2), 0.0).r);
      diffuse.rgb *= 1.0 - NL_CLOUD_SHADOW_STRENGTH * cs * v_color1.w * smoothstep(0.7, 0.95, v_lightmapUV.y);
    }
  #endif

  diffuse.rgb += glow;

#ifdef NL_PLAYER_SHADOW
  if (v_extra.b < 0.9) {
    float pShadow = nlPlayerShadow(v_position, v_shadowData.x, v_shadowData.y);
    float pDist = length(v_position.xz);
    float pFade = clamp(1.0 - pDist/12.0, 0.0, 1.0);
    pShadow *= pFade;

    diffuse.rgb *= (1.0 - pShadow*NL_PLAYER_SHADOW_INTENSITY);

    diffuse.rgb = mix(
      diffuse.rgb,
      diffuse.rgb*NL_PLAYER_SHADOW_COLOR*2.0 + NL_PLAYER_SHADOW_COLOR*0.08,
      pShadow*NL_PLAYER_SHADOW_INTENSITY*0.45
    );
  }
#endif

  //Water Foam Detection
  float wcPos = v_wpos.y + CameraPosition.y;
  float dy_w = abs(dFdy(v_wpos.y));

#if defined(NL_CAUSTIC_INTENSITY) && !(defined(RENDER_AS_BILLBOARDS) || defined(SEASONS))
  if ((env.underwater || blockUnderWater) && v_extra.b < 0.9 && dy_w < 0.0002) {
    highp vec2 causticUV = fract((v_position.xz + CameraPosition.xz) * 0.15);
    float caustic = nlCausticFlip(causticUV, ViewPositionAndTime.w);
    diffuse.rgb += caustic * NL_CAUSTIC_INTENSITY * 0.3;
  }
#endif

  bool isOneBlockUnderwater = ((wcPos <= 62.89 && wcPos > 62.0) || (wcPos <= -60.11 && wcPos > -61.0)) 
    && v_extra.b < 0.9 
    && !(dy_w < 0.0002) 
    && step(0.85, v_lightmapUV.y) * step(v_lightmapUV.y, 0.927) == 1.0; 

  if (isOneBlockUnderwater) {
    float d = 0.865;
    float bpy = fract(v_cpos.y);
    vec3 viewdir = normalize(-v_wpos);

    // Proyección de rayos 3D
    vec2 offset = (d - bpy) * viewdir.xz / viewdir.y;
    vec2 watpos = v_cpos.xz + offset;

    float fade = clamp((d - bpy) / abs(viewdir.y), 0.0, 1.0);
    fade = 1.0 - fade;

    float t = 0.3 * ViewPositionAndTime.w;
    vec2 st = watpos;
    float n = sin(st.x + 3.0*sin(0.5*st.y) + t) * sin(st.y + 3.0*sin(0.5*st.x) - t);
    n = 0.5 + 0.5 * sin(st.x + 2.0*n + 0.2*t) * sin(st.y - 4.0*n + 0.1*t);
    fade = pow(fade, 1.0 + 4.0 * n);

    // Textura procedural de espuma
    float foam = fract(238.084 * sin(dot(floor(16.0 * watpos), vec2(1.32, 141.3))));
    foam *= fade;
    foam = mix(foam, 1.0, fade * fade * fade);

    diffuse.rgb = mix(diffuse.rgb, vec3(1.0, 1.0, 1.3)*3.0, foam);
  }

  if (v_extra.b > 0.9) {
    vec3 waterRefl = v_refl.rgb*v_refl.a;
    #ifdef NL_WATER_NORMALMAP
      if (dy_w < 0.0002 && v_position.y < 0.0) {
        highp vec2 wuv = (v_position.xz + CameraPosition.xz) * NL_WATER_NORMALMAP_SCALE;
        float wt = ViewPositionAndTime.w * NL_WATER_NORMALMAP_SPEED;
        vec2 n1 = texture2D(s_WaterNormal, wuv + vec2(wt, wt*0.6)).rg;
        vec2 n2 = texture2D(s_WaterNormal, vec2(-wuv.y, wuv.x)*1.7 - vec2(wt*0.7, wt*0.4)).rg;
        vec2 nm = (n1 + n2 - 1.0) * 2.0;
        float fadeD = clamp(1.0 - length(v_position.xz)/48.0, 0.0, 1.0);
        float S = NL_WATER_NORMALMAP_STRENGTH * fadeD;
        vec3 N = normalize(vec3(nm.x*S, 1.0, nm.y*S));
        vec3 V = normalize(v_position);
        float cosR = clamp(-dot(N, V), 0.0, 1.0);
        float cos0 = clamp(-V.y, 0.0, 1.0);
        vec3 R = reflect(V, N);
        float tilt = R.y + V.y;
        float fr = clamp(calculateFresnel(cosR, 0.07)/max(calculateFresnel(cos0, 0.07), 0.01), 0.6, 1.4);
        waterRefl = v_refl.rgb * v_refl.a * fr * clamp(1.0 - NL_WATER_NORMALMAP_SKYSHIFT*tilt, 0.8, 1.2);
        #if defined(NL_WATER_SUN_REFLECTION) || defined(NL_WATER_MOON_REFLECTION) || defined(NL_WATER_CLOUD_REFLECTION)
          nl_environment wenv = nlDetectEnvironment(TimeOfDay.x, FogColor.rgb, FogAndDistanceControl.xyz);
          float reflMask = smoothstep(0.7, 0.95, v_lightmapUV.y) * (1.0 - wenv.rainFactor);

          vec3 Va = normalize(ViewPositionAndTime.xyz - v_position);
          vec3 A = reflect(Va, N);
          vec3 glint = vec3(0.0, 0.0, 0.0);
          #ifdef NL_WATER_SUN_REFLECTION
            glint += vec3(1.0, 0.85, 0.65) * NL_WATER_SUN_REFLECTION_INTENSITY * smoothstep(-0.02, 0.12, wenv.sunDir.y)
              * smoothstep(1.0 - 2.0*NL_WATER_SUN_REFLECTION_SIZE, 1.0 - NL_WATER_SUN_REFLECTION_SIZE, dot(wenv.sunDir, A));
          #endif
          #ifdef NL_WATER_MOON_REFLECTION
            glint += vec3(0.6, 0.75, 1.0) * NL_WATER_MOON_REFLECTION_INTENSITY * smoothstep(-0.02, 0.12, wenv.moonDir.y)
              * smoothstep(1.0 - 2.0*NL_WATER_MOON_REFLECTION_SIZE, 1.0 - NL_WATER_MOON_REFLECTION_SIZE, dot(wenv.moonDir, A));
          #endif
          waterRefl += glint * calculateFresnel(cosR, 0.07) * reflMask;

          #ifdef NL_WATER_CLOUD_REFLECTION
            if (R.y > 0.02) {
              highp vec2 cp = R.xz*0.45/(0.015 + 0.035*R.y) + 0.035*(v_position.xz + CameraPosition.xz);
              float ct = ViewPositionAndTime.w*0.005;
              float ca = smoothstep(0.6, 0.7, texture2DLod(s_CloudNoise, vec2((cp.x*0.029 + ct)*0.5, (cp.y*0.029 + ct)*0.2), 0.0).r) * smoothstep(0.0, 0.7, R.y);
              float lum = dot(waterRefl, vec3(0.3, 0.59, 0.11));
              waterRefl = mix(waterRefl, mix(waterRefl*1.7, vec3(lum, lum, lum)*2.2, 0.5), ca*NL_WATER_CLOUD_REFLECTION_STRENGTH*reflMask);
            }
          #endif
        #endif
      }
    #endif
    diffuse.rgb += waterRefl;
  } else if (v_refl.a > 0.0) {
    // reflective effect - only on xz plane
    float dy = abs(dFdy(v_extra.g));
    if (dy < 0.0002) {
      float mask = v_refl.a*(clamp(v_extra.r*10.0,8.2,8.8)-7.8);
      diffuse.rgb *= 1.0 - 0.6*mask;
      diffuse.rgb += v_refl.rgb*mask;
    }
  }

  diffuse.rgb = mix(diffuse.rgb, v_fog.rgb, v_fog.a);

  diffuse.rgb = colorCorrection(diffuse.rgb);

  gl_FragColor = diffuse;
}
