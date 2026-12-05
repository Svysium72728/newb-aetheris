#ifndef INSTANCING
  $input v_worldPos, v_underwaterRainTimeDay, v_fogColor
#endif

#include <bgfx_shader.sh>
#include <newb/config.h>

#ifndef INSTANCING
  #include <newb/main.sh>
  uniform vec4 TimeOfDay;
  uniform vec4 FogColor;
  uniform vec4 FogAndDistanceControl;
#endif

uniform vec4 ViewPositionAndTime;

SAMPLER2D_AUTOREG(s_AuroraNoise);

vec3 GetAuroraComp(vec3 viewDir, highp float time, vec2 fragCoord) {
  float VdotU = clamp(viewDir.y, 0.0, 1.0);
  float visibility = sqrt(max(clamp(VdotU*1.5 - 0.225, 0.0, 1.0), 0.0));
  visibility *= 1.0 - VdotU*0.9;
  if (visibility <= 0.0) {
    return vec3(0.0, 0.0, 0.0);
  }

  float dither = texture2DLod(s_AuroraNoise, fragCoord*0.0078125, 0.0).r;

  highp vec2 wp = viewDir.xz/max(viewDir.y, 0.0001);
  highp vec2 camM = vec2(time*NL_AURORA_COMP_SPEED, 0.0);
  highp float anim = time*0.001;

  float ditherM = dither + 5.0;
  float sampleP = float(NL_AURORA_COMP_LAYERS + 10);
  vec3 aurora = vec3(0.0, 0.0, 0.0);

  for (int i = 0; i < NL_AURORA_COMP_LAYERS; i++) {
    float current = (float(i) + ditherM)/sampleP;
    current *= current;

    highp vec2 pp = wp*(0.8 + current)*11.0 + camM;
    pp *= 0.0007;
    float n = texture2DLod(s_AuroraNoise, fract(pp), 0.0).r;
    n = 1.0 - 2.0*abs(n - 0.5);
    n *= n; n *= n; n *= n; n *= n;
    n *= texture2DLod(s_AuroraNoise, fract(pp*3.0 + anim), 0.0).b;
    n *= texture2DLod(s_AuroraNoise, fract(pp*5.0 - anim), 0.0).b;

    float currentM = 1.0 - current;
    float cm2 = currentM*currentM;
    aurora += n*currentM*mix(NL_AURORA_COMP_COL1, NL_AURORA_COMP_COL2, cm2*cm2);
  }

  aurora *= 1.8;
  return aurora*visibility*NL_AURORA_COMP_BRIGHTNESS/float(NL_AURORA_COMP_LAYERS);
}

void main() {
  #ifndef INSTANCING
    vec3 viewDir = normalize(v_worldPos);

    nl_environment env;
    env.end = false;
    env.nether = false;
    env.underwater = v_underwaterRainTimeDay.x > 0.5;
    env.rainFactor = v_underwaterRainTimeDay.y;
    env.dayFactor = v_underwaterRainTimeDay.w;
    env.fogCol = FogColor.rgb;
    env = calculateSunParams(env, TimeOfDay.x);

    nl_skycolor skycol = nlOverworldSkyColors(env);

    float mask = (1.0-1.0*env.rainFactor)*max(1.0 - 3.0*max(v_fogColor.b, v_fogColor.g), 0.0);

    vec3 skyColor = nlRenderSky(skycol, env, -viewDir, v_underwaterRainTimeDay.z, true);

    #ifdef NL_SHOOTING_STAR
    if (viewDir.y > 0.0 && env.dayFactor < 0.05) {
      skyColor += NL_SHOOTING_STAR*nlRenderShootingStar(viewDir, env.fogCol, v_underwaterRainTimeDay.z);
    }
    #endif

    if (mask > 0.001 && viewDir.y > 0.0) {
    skyColor += GetAuroraComp(viewDir, ViewPositionAndTime.w, gl_FragCoord.xy)*mask;
    }

    skyColor = colorCorrection(skyColor);

    gl_FragColor = vec4(skyColor, 1.0);
  #else
    gl_FragColor = vec4(0.0, 0.0, 0.0, 0.0);
  #endif
}
