"""Render the six included stereo ambiences with NumPy, SciPy, and FFmpeg.

All sounds are synthesized. No field recordings or network resources are required.
Run from the project root. Audio assets are already included in the Android project.
"""
from pathlib import Path
import subprocess
import numpy as np
from scipy.signal import butter, sosfilt

OUT = Path('app/src/main/assets/sounds')
OUT.mkdir(parents=True, exist_ok=True)
FS = 44100
FADE = 4
TAU = np.pi * 2


def soundscape(kind, duration, seed):
    random = np.random.default_rng(seed)
    u = random.uniform
    count = FS * (duration + FADE)
    mix = np.zeros((count, 2), dtype=np.float32)
    t = np.arange(count, dtype=np.float32) / FS

    def noise(n, lo, hi):
        sos = butter(2, [lo, hi], 'bandpass', fs=FS, output='sos')
        x = sosfilt(sos, random.standard_normal(n, dtype=np.float32)).astype(np.float32)
        return x / max(x.std(), .00001)

    def movement(sec):
        knots = np.arange(-sec, duration + FADE + sec, sec)
        return np.interp(t, knots, u(.4, 1., len(knots))).astype(np.float32)

    def bed(lo, hi, level, corr=.5):
        base = noise(count, lo, hi) * np.sqrt(corr)
        for channel in range(2):
            mix[:, channel] += level * (base + noise(count, lo, hi) * np.sqrt(1-corr))

    def event(start, x, pan):
        # Small interaural delays and equal-power panning.
        for ch in range(2):
            direction = (ch*2-1) * pan
            i = int(FS * (start + max(0., -direction*.00049)))
            n = min(len(x), count - i)
            if n > 0:
                mix[i:i+n, ch] += x[:n] * np.sqrt(.5 + direction * .43)

    def grain(start, length, lo, hi, level, pan, attack=.03):
        time = np.arange(int(length*FS)) / (FS*length)
        env = np.minimum(time / attack, 1) * np.exp(-4*time) * (1-time)
        event(start, noise(len(time), lo, hi) * env * level, pan)

    def drops(rate, base, gain, splash=False):
        for _ in range(int(duration*rate)):
            f = base * 2**u(-.95,1.1)
            tau = u(.004,.023)
            d = np.arange(int(tau*FS*6))/FS
            x = np.sin(TAU*f*d*(1+.19*np.exp(-d*95))) * np.minimum(d*3500,1) * np.exp(-d/tau)
            if splash:
                x = .35*x + .50*noise(len(d), 550, 5600)*np.exp(-d/(tau*.56))*np.minimum(d*6000,1)
            event(u(0,duration+FADE), x * gain * u(.17,1.2), u(-1,1))

    if kind == 'rain':
        bed(40,410,.036 * movement(7),.72)
        bed(320,3200,.032 * (.51+movement(3.5)),.32)
        bed(2700,11500,.012 * movement(2.1),.18)
        drops(19, 1670, .157, True)
        drops(1.8, 640, .085)
        for i in np.arange(8,duration,37):
            grain(i+u(0,12), 11, 30, 110, .098, u(-.7,.7), .18)
    elif kind == 'tide':
        phase = t*.69 + 1.05*np.sin(t*.132) + .5*np.sin(t*.26)
        roll = (.5 + .5*np.sin(phase))**1.6
        foam = (.5 + .5*np.sin(phase-1.1))**2.6
        bed(35,190, (.024 + .060*roll) * movement(16), .69)
        bed(125,1100, .007+.041*roll*movement(6), .39)
        bed(750,6100, (.003+.029*foam)*movement(5),.17)
        bed(4350,10500,(.0018+.008*foam)*movement(3),.12)
        for i in np.arange(2,duration,3.7):
            grain(i+u(-1,1),u(2,5),390,3400,.023,u(-1,1),.27)
    elif kind == 'hearth':
        bed(40,220,.040*movement(3.5),.68)
        bed(260,1600,.012*movement(1.8),.46)
        bed(1200,7500,.005*movement(1.3),.21)
        for _ in range(duration*2):
            i = u(0,duration+FADE)
            pan = u(-.92,.92)
            grain(i, u(.025,.17), 100, u(750,2200), u(.018,.101), pan, .01)
            for k in range(random.integers(1,6)):
                grain(i+u(.001,.31),u(.006,.041),1100,7500,u(.012,.094),pan+u(-.05,.05))
        # Breath-modulated low cat purr.
        phase = TAU*24.2*t + np.sin(2.2*t)
        purr = sum((np.sin(k*phase) / k) for k in range(2,9))
        purr *= .060*movement(8)*(.48+.52*np.abs(np.sin(1.22*t)))
        event(0,purr,-.32)
    elif kind == 'chime':
        breeze = movement(8)
        bed(70,480,.021*breeze,.4)
        bed(430,5000,.012*movement(3)*breeze,.26)
        for i in np.arange(1,duration,1.75):
            grain(i+u(-.7,.7),u(2,4),1700,6800,.009,u(-1,1),.34)
        for i in np.arange(2,duration-3,8.25):
            start = i + u(-1.,2.7)
            p = u(-.63,.63)
            key = random.choice([587.33,659.255,783.991,880.,987.767])
            for j in range(random.integers(2,5)):
                f = key * random.choice([1.,1.5,2.]) * u(.998,1.002)
                time = np.arange(5*FS)/FS
                glass = sum(g*np.sin(f*r*TAU*time)*np.exp(-dec*time)
                            for r,g,dec in [(1,1,1.36),(1.002,.46,1.31),(2.63,.26,3.4),(4.36,.11,6.3)])
                glass *= np.minimum(1,time/.003) * np.minimum(1,(5-time)/.15)
                event(start, glass*u(.019,.041),p)
                start += u(.15,.87)
                p = np.clip(p+u(-.23,.23),-.82,.82)
    elif kind == 'pages':
        bed(55,375,.024*movement(9),.78)
        bed(280,2500,.009*movement(4),.43)
        bed(2700,8200,.003*movement(3),.29)
        for i in np.arange(.7,duration,12):
            start = i+u(0,.85)
            for j in range(24):
                d = u(.06,.24)
                grain(start, d, u(250,700),u(3000,6100),u(.018,.051),j/32-.38,.23)
                start += d*.82 + u(.009,.095)
            # Layered rustle, moving across the sound field as the sheet falls.
            start = i+u(7.7,9.4)
            for k in range(14):
                grain(start + k*.051, u(.15,.37), 310, 4100, u(.012,.037), .65-k*.1,.21)
            grain(start+.32,.8,95,710,.061,-.12,.19)
            grain(start+.83,.27,85,490,.075,-.58,.04)
    elif kind == 'brook':
        bed(75,540,.022*movement(5),.41)
        bed(270,2090,.023*(.41+movement(2)),.27)
        bed(1600,7100,.009*movement(2.6),.2)
        drops(22,1130,.042)
        drops(8,2190,.064,True)
        for i in np.arange(2,duration,3.7):
            f = u(3150,3920)
            p = u(-.94,.94)
            start = i+u(-1.,1.)
            for j in range(random.integers(3,7)):
                time = np.arange(int(.089*FS))/FS
                trill = np.sin(time*np.pi/.089)**1.35 * np.sin(f*TAU*time + 3.2*np.sin(60*time))
                event(start+j*.147,trill*.013,p)
    n = FS*FADE
    # Crossfade into the beginning so repeating one track doesn't create a hard seam.
    a = np.linspace(0,np.pi/2,n)[:,None]
    mix[:n] = np.cos(a)*mix[-n:] + np.sin(a)*mix[:n]
    mix = mix[:-n]
    mix = (.81*np.tanh(mix*(.068/mix.std())/.81)).astype('<f4')
    print(kind, 'rms', mix.std(), 'peak',np.abs(mix).max(),flush=True)
    subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-f','f32le','-ar',str(FS),
                    '-ac','2','-i','pipe:0','-c:a','libvorbis','-q:a','2.6',
                    '-metadata','artist=眠屿','-metadata','title='+kind,str(OUT/(kind+'.ogg'))],
                   input=mix.tobytes(),check=True)


if __name__ == '__main__':
    for index, (name, seconds) in enumerate([('rain',180),('tide',150),('hearth',165),
                                              ('chime',135),('pages',126),('brook',155)]):
        soundscape(name,seconds,4463+index)
