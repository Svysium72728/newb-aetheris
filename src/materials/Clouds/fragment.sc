$input v_color0
#include <newb/config.h>
#if NL_CLOUD_TYPE >= 2
  $input v_color1, v_color2, v_dayFactor
#endif

#include <bgfx_shader.sh>
#include <newb/main.sh>

uniform vec4 CameraPosition;

#define NL_CLOUD_PARAMS(x) NL_CLOUD2##x##STEPS, NL_CLOUD2##x##THICKNESS, NL_CLOUD2##x##RAIN_THICKNESS, NL_CLOUD2##x##VELOCITY, NL_CLOUD2##x##SCALE, NL_CLOUD2##x##DENSITY, NL_CLOUD2##x##SHAPE

SAMPLER2D_AUTOREG(s_CloudNoise);

vec4 renderCloudsTex(highp vec2 p, highp float t, float rain, vec3 horizonCol, vec3 zenithCol, const vec2 scale, const float velocity, const float shadow, const float dayFactor) {
  p *= scale;
  t *= velocity;

  highp vec2 q = 1.4 * p.yx + vec2(7.8, 9.2);
  vec2 ab = texture2D(s_CloudNoise, vec2((p.x + t)*0.5, (p.y + t)*0.2)).rg;
  vec2 cd = texture2D(s_CloudNoise, vec2((q.x + 0.5*t)*0.5, (q.y + 0.5*t)*0.2)).rg;

  float a = smoothstep(0.6 - 0.12*rain, 0.7 - 0.12*rain, ab.x);
  float c = smoothstep(0.6 - 0.12*rain, 0.7 - 0.12*rain, cd.x);
  float b = ab.y * smoothstep(0.2, 0.8, ab.y);
  float d = cd.y * smoothstep(0.2, 0.8, cd.y);

  vec4 col;
  col.a = a + c*(1.0-a);
  float dayMask = smoothstep(0.0,0.20,dayFactor);
  float horizonIntensity = mix(NL_CLOUD3_NIGHT_HORIZON_INTENSITY,NL_CLOUD3_DAY_HORIZON_INTENSITY,dayMask);
  col.rgb = (horizonCol + horizonCol.ggg)*horizonIntensity;
  col.rgb = mix(col.rgb, 0.5*(zenithCol + zenithCol.ggg), shadow*mix(b, d, c));
  col.rgb *= 1.0-0.7*rain;
  return col;
}

void main() {
  vec4 color = v_color0;

  #if NL_CLOUD_TYPE >= 2
    vec3 vDir = normalize(v_color0.xyz);
    vec3 cloudPos = v_color0.xyz;
    cloudPos.xz += CameraPosition.xz;

    #if NL_CLOUD_TYPE == 2
      color = renderCloudsRounded(vDir, cloudPos, v_color1.w, v_color2.w, v_color2.rgb, v_color1.rgb, NL_CLOUD_PARAMS(_));

      #ifdef NL_CLOUD2_LAYER2
        vec2 parallax = vDir.xz / abs(vDir.y) * NL_CLOUD2_LAYER2_OFFSET;
        vec3 offsetPos = cloudPos;
        offsetPos.xz += parallax;
        vec4 color2 = renderCloudsRounded(vDir, offsetPos, v_color1.a, v_color2.a*2.0, v_color2.rgb, v_color1.rgb, NL_CLOUD_PARAMS(_LAYER2_));
        color = mix(color2, color, 0.2 + 0.8*color.a);
      #endif

      #ifdef NL_AURORA
        color += renderAurora(cloudPos, v_color2.a, v_color1.a, v_dayFactor)*(1.0-0.95*color.a);
      #endif

      color.a *= v_color0.a;
    #else
      if (vDir.y <= 0.0) { gl_FragColor = vec4(0.0,0.0,0.0,0.0); return; }

      vDir.xz *= 0.3 + v_color0.w; // height parallax

      vec2 p = (vDir.xz)/(0.015 + 0.035*abs(vDir.y));
      p += 0.035*CameraPosition.xz;

      vec4 clouds = renderCloudsTex(p, v_color2.w, v_color1.w, v_color2.rgb, v_color1.rgb, NL_CLOUD3_SCALE, NL_CLOUD3_SPEED, NL_CLOUD3_SHADOW, v_dayFactor);
      color = clouds;

      #ifdef NL_AURORA
        p.xy *= 34.7;
        color += renderAurora(p.xyy, v_color2.w, v_color1.w, v_dayFactor)*(1.0-0.95*color.a);
      #endif

      color.a *= smoothstep(0.0, 0.7, vDir.y);
    #endif

    color.rgb = colorCorrection(color.rgb);
  #endif

  gl_FragColor = color;
}
