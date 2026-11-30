// VP9 decoded by libvpx for AppVp9Decoder (SovEmu#342), on up to four threads with libvpx's row
// multithreading and multithreaded loop filter. A 4:4:4 frame (profile 1) comes
// back as I420 at twice its size: luma doubled, each pixel a 2×2 block, and the full-resolution
// chroma kept as it is, which is exactly 4:2:0's chroma at that size. So the rest of the app
// (WebRTC's I420 path, the display filters) draws every pixel's own colour, as the server's 2×
// pre-scale sends it, from a stream a quarter that size. A frame too large to double, and a
// 4:2:0 one, come back at their own size, chroma averaged or copied.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "vpx/vp8dx.h"
#include "vpx/vpx_decoder.h"

// The largest frame doubled, width by height: the server's own pre-scale limit.
#define DOUBLE_MAX_W 704
#define DOUBLE_MAX_H 480

typedef struct {
  vpx_codec_ctx_t codec;
  vpx_image_t *image;  // the last frame decoded, valid until the next decode
} decoder;

JNIEXPORT jlong JNICALL Java_media_sovereign_sovemu_AppVp9Decoder_nativeOpen(
    JNIEnv *env, jclass cls, jint threads) {
  (void)env;
  (void)cls;
  decoder *d = calloc(1, sizeof(decoder));
  if (!d) return 0;
  vpx_codec_dec_cfg_t cfg = {.threads = threads > 0 ? (unsigned)threads : 1};
  if (vpx_codec_dec_init(&d->codec, vpx_codec_vp9_dx(), &cfg, 0) != VPX_CODEC_OK) {
    free(d);
    return 0;
  }
  if (threads > 1) {
    // Rows decoded in parallel within each tile, and the loop filter across threads: a 640-wide
    // frame has only two tile columns, so tiles alone would keep two cores busy at most.
    vpx_codec_control(&d->codec, VP9D_SET_ROW_MT, 1);
    vpx_codec_control(&d->codec, VP9D_SET_LOOP_FILTER_OPT, 1);
  }
  return (jlong)(intptr_t)d;
}

JNIEXPORT void JNICALL Java_media_sovereign_sovemu_AppVp9Decoder_nativeClose(
    JNIEnv *env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  decoder *d = (decoder *)(intptr_t)handle;
  if (!d) return;
  vpx_codec_destroy(&d->codec);
  free(d);
}

static int doubled(const vpx_image_t *img) {
  return img->x_chroma_shift == 0 && img->y_chroma_shift == 0 && img->d_w * 2 <= DOUBLE_MAX_W &&
         img->d_h * 2 <= DOUBLE_MAX_H;
}

// Decodes `size` bytes of `data` (a direct buffer). Returns the output frame as
// (width << 20 | height << 4 | full_chroma), 0 if no frame came out, or -1 on an error.
JNIEXPORT jlong JNICALL Java_media_sovereign_sovemu_AppVp9Decoder_nativeDecode(
    JNIEnv *env, jclass cls, jlong handle, jobject data, jint size) {
  (void)cls;
  decoder *d = (decoder *)(intptr_t)handle;
  const uint8_t *bytes = (*env)->GetDirectBufferAddress(env, data);
  if (!d || !bytes) return -1;
  if (vpx_codec_decode(&d->codec, bytes, (unsigned)size, NULL, 0) != VPX_CODEC_OK) return -1;
  vpx_codec_iter_t iter = NULL;
  d->image = vpx_codec_get_frame(&d->codec, &iter);
  vpx_image_t *img = d->image;
  if (!img) return 0;
  if (img->fmt != VPX_IMG_FMT_I444 && img->fmt != VPX_IMG_FMT_I420) return -1;
  int scale = doubled(img) ? 2 : 1;
  int full = img->x_chroma_shift == 0 && img->y_chroma_shift == 0;
  return ((jlong)(img->d_w * scale) << 20) | ((jlong)(img->d_h * scale) << 4) | full;
}

// Writes the last decoded frame into an I420 buffer of the size nativeDecode returned.
JNIEXPORT jboolean JNICALL Java_media_sovereign_sovemu_AppVp9Decoder_nativeCopy(
    JNIEnv *env, jclass cls, jlong handle, jobject y, jint y_stride, jobject u, jint u_stride,
    jobject v, jint v_stride) {
  (void)cls;
  decoder *d = (decoder *)(intptr_t)handle;
  uint8_t *oy = (*env)->GetDirectBufferAddress(env, y);
  uint8_t *ou = (*env)->GetDirectBufferAddress(env, u);
  uint8_t *ov = (*env)->GetDirectBufferAddress(env, v);
  if (!d || !d->image || !oy || !ou || !ov) return JNI_FALSE;
  const vpx_image_t *img = d->image;
  const int w = (int)img->d_w, h = (int)img->d_h;
  const uint8_t *sy = img->planes[0], *su = img->planes[1], *sv = img->planes[2];
  const int sys = img->stride[0], sus = img->stride[1], svs = img->stride[2];
  const int full = img->x_chroma_shift == 0 && img->y_chroma_shift == 0;

  if (full && doubled(img)) {
    // Luma doubled into 2×2 blocks; chroma, already one sample per output 2×2 block, copied.
    for (int r = 0; r < h; r++) {
      const uint8_t *src = sy + r * sys;
      uint8_t *a = oy + (2 * r) * y_stride, *b = a + y_stride;
      for (int x = 0; x < w; x++) a[2 * x] = a[2 * x + 1] = src[x];
      memcpy(b, a, (size_t)(2 * w));
      memcpy(ou + r * u_stride, su + r * sus, (size_t)w);
      memcpy(ov + r * v_stride, sv + r * svs, (size_t)w);
    }
    return JNI_TRUE;
  }
  for (int r = 0; r < h; r++) memcpy(oy + r * y_stride, sy + r * sys, (size_t)w);
  const int cw = (w + 1) / 2, ch = (h + 1) / 2;
  if (!full) {
    for (int r = 0; r < ch; r++) {
      memcpy(ou + r * u_stride, su + r * sus, (size_t)cw);
      memcpy(ov + r * v_stride, sv + r * svs, (size_t)cw);
    }
    return JNI_TRUE;
  }
  // Too large to double: 4:4:4 averaged down to 4:2:0, as the encoder would have.
  for (int r = 0; r < ch; r++) {
    const int r0 = 2 * r, r1 = r0 + 1 < h ? r0 + 1 : r0;
    for (int x = 0; x < cw; x++) {
      const int x0 = 2 * x, x1 = x0 + 1 < w ? x0 + 1 : x0;
      ou[r * u_stride + x] = (uint8_t)((su[r0 * sus + x0] + su[r0 * sus + x1] +
                                        su[r1 * sus + x0] + su[r1 * sus + x1] + 2) >> 2);
      ov[r * v_stride + x] = (uint8_t)((sv[r0 * svs + x0] + sv[r0 * svs + x1] +
                                        sv[r1 * svs + x0] + sv[r1 * svs + x1] + 2) >> 2);
    }
  }
  return JNI_TRUE;
}
