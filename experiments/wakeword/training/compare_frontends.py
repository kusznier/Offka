"""Reproduce the upstream TensorFlow branch settings without optional audio imports."""
import numpy as np
import tensorflow as tf
from tensorflow.lite.experimental.microfrontend.python.ops.audio_microfrontend_op import audio_microfrontend

from train import features


def micro(pcm):
    with tf.device("/cpu:0"):
        return audio_microfrontend(tf.convert_to_tensor(pcm), sample_rate=16000,
                                   window_size=30, window_step=10, num_channels=40,
                                   upper_band_limit=7500, lower_band_limit=125,
                                   enable_pcan=True, min_signal_remaining=.05,
                                   out_scale=1, out_type=tf.uint16).numpy().astype(float)


def fixtures():
    rng = np.random.default_rng(1718)
    t = np.arange(48000)/16000
    tone = 5000*np.sin(2*np.pi*600*t)
    wind = np.convolve(rng.normal(size=len(t)), np.ones(80)*300, "same")
    burst = rng.normal(size=len(t))*5000*np.exp(-((t-1.5)/.08)**2)
    return [x.astype(np.int16) for x in (tone, tone*.2, tone+wind, tone+burst)]


if __name__ == "__main__":
    for frontend in (features, micro):
        baseline, *variants = map(frontend, fixtures())
        print(frontend.__name__, baseline.shape,
              [round(float(np.linalg.norm(x-baseline)/np.linalg.norm(baseline)), 4)
               for x in variants])
