import React, {useEffect, useState} from 'react';
import {
    AbsoluteFill, Audio, Easing, Freeze, OffthreadVideo, Sequence,
    cancelRender, continueRender, delayRender, interpolate, staticFile, useCurrentFrame,
} from 'remotion';

const FONT = 'InterOrbit, MiSansOrbit, sans-serif';
const WHITE = '#f7fafb';
const MINT = '#a5f3de';
const BLUE = '#9fd1ff';
const MUTED = '#9aaab4';
const clamp = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'} as const;
const OUT = Easing.bezier(0.16, 1, 0.3, 1);
const SMOOTH = Easing.bezier(0.65, 0, 0.35, 1);

const reveal = (frame: number, start: number, end: number, from = 0, to = 1, easing = OUT) =>
    interpolate(frame, [start, end], [from, to], {...clamp, easing});

const fontsReady = typeof document === 'undefined' ? Promise.resolve() : Promise.all([
    ['MiSansOrbit', 'misans_semibold.ttf', '600'],
    ['MiSansOrbit', 'misans_regular.ttf', '400'],
    ['InterOrbit', 'InterDisplay-SemiBold.woff2', '600'],
    ['InterOrbit', 'InterDisplay-Medium.woff2', '400'],
].map(async ([family, file, weight]) => {
    const face = new FontFace(family, `url("${staticFile(`fonts/${file}`)}")`, {weight});
    await face.load();
    document.fonts.add(face);
}));

const Fonts: React.FC = () => {
    const [handle] = useState(() => delayRender('Load Orbit promo fonts'));
    useEffect(() => {
        fontsReady.then(() => continueRender(handle)).catch(cancelRender);
        return () => continueRender(handle);
    }, [handle]);
    return null;
};

const Film: React.FC<{name: string; start?: number; style?: React.CSSProperties}> = ({name, start = 0, style}) => (
    <OffthreadVideo
        src={staticFile(`clips/${name}.mp4`)}
        startFrom={Math.round(start * 60)}
        muted
        style={{width: '100%', height: '100%', objectFit: 'cover', display: 'block', ...style}}
    />
);

const textStyle: React.CSSProperties = {
    fontFamily: FONT,
    fontWeight: 600,
    letterSpacing: '-0.055em',
    color: WHITE,
};

const Title: React.FC<{
    children: React.ReactNode;
    at?: number;
    size?: number;
    color?: string;
    style?: React.CSSProperties;
}> = ({children, at = 0, size = 100, color = WHITE, style}) => {
    const frame = useCurrentFrame();
    const amount = reveal(frame, at, at + 42);
    return <div style={{...textStyle, fontSize: size, lineHeight: 1.08, color, opacity: amount,
        transform: `translateY(${(1 - amount) * 34}px)`, ...style}}>{children}</div>;
};

const Eyebrow: React.FC<{children: React.ReactNode; style?: React.CSSProperties}> = ({children, style}) => (
    <div style={{fontFamily: FONT, fontSize: 20, fontWeight: 400, letterSpacing: '.16em', color: MUTED, ...style}}>
        {children}
    </div>
);

const Wordmark: React.FC<{small?: boolean}> = ({small = false}) => (
    <div style={{...textStyle, fontSize: small ? 28 : 46, letterSpacing: '-.045em'}}>
        TV <span style={{color: '#6e8790', padding: '0 .14em'}}>·</span> JetStream
    </div>
);

const Pill: React.FC<{children: React.ReactNode; color?: string; style?: React.CSSProperties}> = ({children, color = MINT, style}) => (
    <div style={{fontFamily: FONT, fontSize: 18, letterSpacing: '.02em', color, padding: '10px 16px',
        border: `1px solid ${color}55`, borderRadius: 999, background: `${color}10`, ...style}}>{children}</div>
);

const OrbitField: React.FC<{accent?: string; grid?: boolean}> = ({accent = '#8ae9d8', grid = true}) => {
    const frame = useCurrentFrame();
    const drift = Math.sin(frame / 180) * 24;
    return <AbsoluteFill style={{background: '#070a0d', overflow: 'hidden'}}>
        <div style={{position: 'absolute', width: 1500, height: 1100, left: 690 + drift, top: -260,
            borderRadius: '50%', background: `radial-gradient(ellipse, ${accent}2c, transparent 64%)`,
            filter: 'blur(1px)'}}/>
        <div style={{position: 'absolute', width: 900, height: 900, left: -420 - drift, top: 410,
            borderRadius: '50%', border: `1px solid ${accent}1f`, boxShadow: `0 0 90px ${accent}18`}}/>
        <div style={{position: 'absolute', width: 1260, height: 1260, left: 740 + drift, top: 260,
            borderRadius: '50%', border: `1px solid ${accent}12`, transform: `rotate(${frame / 55}deg)`}}/>
        {grid && <div style={{position: 'absolute', inset: 0, opacity: .28, backgroundImage:
            'linear-gradient(#ffffff08 1px, transparent 1px),linear-gradient(90deg,#ffffff08 1px,transparent 1px)',
            backgroundSize: '84px 84px', transform: `translate(${(frame % 84) / 6}px, ${(frame % 84) / 10}px)`}}/>}
        <div style={{position: 'absolute', inset: 0, background:
            'radial-gradient(ellipse at center, transparent 35%, #02030499 100%)'}}/>
        <div style={{position: 'absolute', left: 0, right: 0, bottom: 0, height: 310,
            background: 'linear-gradient(transparent,#020304e6)'}}/>
    </AbsoluteFill>;
};

const Node: React.FC<{x: number; y: number; color?: string; delay?: number}> = ({x, y, color = MINT, delay = 0}) => {
    const frame = useCurrentFrame();
    const pulse = .65 + Math.sin((frame + delay) / 14) * .22;
    return <div style={{position: 'absolute', left: x, top: y, width: 12, height: 12, borderRadius: '50%',
        background: color, opacity: pulse, boxShadow: `0 0 0 6px ${color}18, 0 0 24px ${color}`}}/>;
};

const Beam: React.FC<{x: number; y: number; width: number; rotate?: number; color?: string; delay?: number}> =
({x, y, width, rotate = 0, color = MINT, delay = 0}) => {
    const frame = useCurrentFrame();
    const amount = reveal(frame, delay, delay + 50);
    return <div style={{position: 'absolute', left: x, top: y, width, height: 1, transformOrigin: 'left center',
        transform: `rotate(${rotate}deg) scaleX(${amount})`, background: `linear-gradient(90deg,${color}00,${color}b8,${color}00)`,
        opacity: amount}}/>;
};

const Screen: React.FC<{children: React.ReactNode; width?: number; style?: React.CSSProperties}> = ({children, width = 1280, style}) => (
    <div style={{width, aspectRatio: '16 / 9', padding: 6, borderRadius: 22,
        background: 'linear-gradient(145deg,#e5f8f680,#7c949c32 35%,#1c293055 74%)',
        boxShadow: '0 58px 110px #000b, 0 0 0 1px #ffffff18', ...style}}>
        <div style={{width: '100%', height: '100%', overflow: 'hidden', borderRadius: 16, background: '#050607', position: 'relative'}}>
            {children}
        </div>
    </div>
);

const Corner: React.FC<{label: string; value: string; right?: boolean; style?: React.CSSProperties}> = ({label, value, right = false, style}) => (
    <div style={{fontFamily: FONT, color: '#b8c4c9', fontSize: 16, display: 'flex', flexDirection: 'column',
        alignItems: right ? 'flex-end' : 'flex-start', gap: 5, ...style}}>
        <span style={{fontSize: 12, letterSpacing: '.15em', color: '#73838b'}}>{label}</span>
        <span style={{letterSpacing: '.05em'}}>{value}</span>
    </div>
);

const Intro: React.FC = () => {
    const frame = useCurrentFrame();
    const screen = reveal(frame, 55, 180, 0, 1, SMOOTH);
    const copy = 1 - reveal(frame, 255, 330);
    return <AbsoluteFill>
        <OrbitField accent="#80e6d7"/>
        <div style={{position: 'absolute', top: 76, left: 104, opacity: reveal(frame, 8, 42)}}><Wordmark small/></div>
        <div style={{position: 'absolute', left: 104, top: 285, opacity: copy}}>
            <Eyebrow>ANDROID TV · X20 实机体验</Eyebrow>
            <Title at={16} size={122} style={{marginTop: 30}}>一按，</Title>
            <Title at={44} size={122} color={MINT}>进入你的片库。</Title>
        </div>
        <div style={{position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center',
            opacity: screen, transform: `translateY(${(1 - screen) * 80}px) scale(${.82 + screen * .18})`}}>
            <Screen width={1550}><Film name="hero" start={1.1}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 104, bottom: 68, opacity: copy}}><Eyebrow>01 / ONE REMOTE · MANY WORLDS</Eyebrow></div>
        <div style={{position: 'absolute', right: 116, bottom: 70, display: 'flex', gap: 12, opacity: screen}}>
            <Pill>发现</Pill><Pill color={BLUE}>播放</Pill><Pill color="#d7b5ff">追更</Pill>
        </div>
    </AbsoluteFill>;
};

const Discover: React.FC = () => {
    const frame = useCurrentFrame();
    const card = reveal(frame, 8, 62);
    return <AbsoluteFill>
        <OrbitField accent="#71c9ff"/>
        <Node x={1570} y={215} color={BLUE}/><Beam x={1360} y={222} width={250} rotate={-14} color={BLUE} delay={15}/>
        <div style={{position: 'absolute', left: 108, top: 100}}><Eyebrow>02 / DISCOVER</Eyebrow></div>
        <div style={{position: 'absolute', left: 108, top: 238, width: 550}}>
            <Title size={100}>让焦点，</Title><Title at={24} size={100} color={BLUE}>带你往前。</Title>
            <div style={{fontFamily: FONT, color: MUTED, fontSize: 27, lineHeight: 1.6, marginTop: 34, opacity: reveal(frame, 58, 100)}}>
                电影、动画、剧集<br/>按你的节奏铺开。
            </div>
            <div style={{display: 'flex', gap: 10, marginTop: 38, opacity: reveal(frame, 85, 125)}}>
                <Pill color={BLUE}>电影</Pill><Pill color="#d7b5ff">剧集</Pill><Pill color={MINT}>动画</Pill>
            </div>
        </div>
        <div style={{position: 'absolute', left: 720, top: 168, opacity: card,
            transform: `translateX(${(1 - card) * 150}px) rotateY(${interpolate(frame, [0, 480], [-8, -3], clamp)}deg)`}}>
            <Screen width={1160}><Film name="browse" start={1.8}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 108, bottom: 62, display: 'flex', alignItems: 'center', gap: 22}}>
            <span style={{fontFamily: FONT, color: '#667983', fontSize: 16, letterSpacing: '.16em'}}>FOCUS / 01</span>
            <div style={{width: 180, height: 2, background: '#ffffff1a'}}><div style={{height: '100%', width: `${Math.min(100, frame / 4)}%`, background: BLUE}}/></div>
        </div>
    </AbsoluteFill>;
};

const Detail: React.FC = () => {
    const frame = useCurrentFrame();
    const amount = reveal(frame, 12, 70);
    const details = reveal(frame, 78, 118);
    return <AbsoluteFill>
        <OrbitField accent="#d1a5ff"/>
        <div style={{position: 'absolute', left: 106, top: 94}}><Eyebrow>03 / UNDERSTAND</Eyebrow></div>
        <div style={{position: 'absolute', left: 106, top: 190}}><Title size={88}>一部片，</Title><Title at={24} size={88} color="#d7b5ff">完整看懂。</Title></div>
        <div style={{position: 'absolute', left: 190, top: 360, opacity: amount,
            transform: `translateY(${(1 - amount) * 65}px)`}}>
            <Screen width={1190}><Film name="detail" start={2.4}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 1410, top: 346, width: 330, opacity: details,
            transform: `translateX(${(1 - details) * 45}px)`}}>
            <div style={{height: 1, background: '#d7b5ff99', marginBottom: 25}}/>
            <Corner label="DETAIL" value="故事 · 评分 · 演职员"/>
            <div style={{height: 1, background: '#ffffff16', margin: '28px 0'}}/>
            <Corner label="SOURCE" value="来源随时切换"/>
            <div style={{height: 1, background: '#ffffff16', margin: '28px 0'}}/>
            <Corner label="KEEP" value="收藏，留给下一次"/>
        </div>
        <div style={{position: 'absolute', left: 106, bottom: 64, opacity: details}}><Wordmark small/></div>
    </AbsoluteFill>;
};

const Playback: React.FC = () => {
    const frame = useCurrentFrame();
    const filmIn = reveal(frame, 0, 30);
    const hud = reveal(frame, 120, 176);
    const leave = reveal(frame, 620, 680);
    return <AbsoluteFill style={{background: '#050709'}}>
        <div style={{position: 'absolute', inset: 0, opacity: filmIn, transform: `scale(${1.04 - filmIn * .04})`}}>
            <Film name="playback" start={1.25}/>
        </div>
        <AbsoluteFill style={{background: 'linear-gradient(#020305c4,transparent 30%,transparent 56%,#020305ef)'}}/>
        <div style={{position: 'absolute', left: 106, top: 92, opacity: 1 - reveal(frame, 90, 138)}}>
            <Eyebrow>04 / PLAY</Eyebrow>
            <Title at={10} size={96} style={{marginTop: 22}}>坐下，好戏开始。</Title>
        </div>
        <div style={{position: 'absolute', left: 106, right: 106, bottom: 86, opacity: hud}}>
            <div style={{height: 3, background: '#ffffff30', position: 'relative'}}>
                <div style={{position: 'absolute', inset: '0 auto 0 0', width: `${Math.min(100, Math.max(4, (frame - 120) / 4.4))}%`, background: MINT}}/>
                <div style={{position: 'absolute', top: -4, left: `${Math.min(100, Math.max(4, (frame - 120) / 4.4))}%`, width: 11, height: 11, borderRadius: '50%', background: WHITE, transform: 'translateX(-50%)'}}/>
            </div>
            <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: 22}}>
                <div style={{display: 'flex', gap: 12}}>
                    <Pill>播放控制</Pill><Pill color={BLUE}>字幕</Pill><Pill color="#d7b5ff">倍速</Pill>
                </div>
                <Eyebrow style={{letterSpacing: '.06em'}}>进度 · 音轨 · 全屏</Eyebrow>
            </div>
        </div>
        <div style={{position: 'absolute', right: 106, top: 92, opacity: hud}}><Eyebrow>LIVE FRAME / 04</Eyebrow></div>
        {leave > 0 && <div style={{position: 'absolute', inset: 0, background: '#070a0d', opacity: leave}}/>}
    </AbsoluteFill>;
};

const Calendar: React.FC = () => {
    const frame = useCurrentFrame();
    const amount = reveal(frame, 0, 55);
    const lines = reveal(frame, 60, 115);
    return <AbsoluteFill>
        <OrbitField accent="#7de5bc"/>
        <Node x={1510} y={280} color={MINT} delay={8}/><Node x={1585} y={395} color={MINT} delay={20}/>
        <Beam x={1200} y={287} width={310} rotate={8} color={MINT} delay={28}/>
        <Beam x={1300} y={410} width={240} rotate={-20} color={MINT} delay={44}/>
        <div style={{position: 'absolute', left: 106, top: 100}}><Eyebrow>05 / FOLLOW</Eyebrow></div>
        <div style={{position: 'absolute', left: 106, top: 242}}>
            <Title size={98}>下一集的日子，</Title><Title at={24} size={98} color={MINT}>替你记着。</Title>
            <div style={{fontFamily: FONT, fontSize: 26, color: MUTED, marginTop: 34, opacity: lines}}>追更、日历、来源，一页看清。</div>
        </div>
        <div style={{position: 'absolute', left: 740, top: 196, opacity: amount,
            transform: `translateX(${(1 - amount) * 130}px) rotateY(-4deg)`}}>
            <Screen width={1120}><Freeze frame={34}><Film name="calendar"/></Freeze></Screen>
        </div>
        <div style={{position: 'absolute', left: 106, bottom: 66, display: 'flex', gap: 13, opacity: lines}}>
            <Pill color={MINT}>追更</Pill><Pill color={BLUE}>日历</Pill><Pill color="#d7b5ff">多来源</Pill>
        </div>
    </AbsoluteFill>;
};

const Theme: React.FC = () => {
    const frame = useCurrentFrame();
    const split = reveal(frame, 45, 275, 0, 1, SMOOTH);
    const copy = reveal(frame, 12, 65);
    return <AbsoluteFill>
        <OrbitField accent="#9eb9df"/>
        <div style={{position: 'absolute', left: 106, top: 94}}><Eyebrow>06 / YOUR SPACE</Eyebrow></div>
        <div style={{position: 'absolute', left: 106, top: 186, opacity: copy}}><Title size={88}>深与浅，</Title><Title at={26} size={88} color="#b6d2ff">跟着你变。</Title></div>
        <div style={{position: 'absolute', left: 176, top: 378}}>
            <Screen width={1370}>
                <Film name="dark" start={2.2}/>
                <AbsoluteFill style={{clipPath: `inset(0 ${100 - split * 100}% 0 0)`}}><Film name="light" start={2.2}/></AbsoluteFill>
                <div style={{position: 'absolute', top: 0, bottom: 0, left: `${split * 100}%`, width: 3,
                    background: WHITE, boxShadow: '0 0 24px #fff'}}/>
                <div style={{position: 'absolute', top: 24, left: `calc(${split * 100}% - 43px)`, padding: '8px 12px', borderRadius: 12,
                    background: '#050709b8', fontFamily: FONT, fontSize: 14, color: WHITE, letterSpacing: '.1em'}}>
                    {split < .5 ? 'DARK' : 'LIGHT'}
                </div>
            </Screen>
        </div>
        <div style={{position: 'absolute', right: 132, bottom: 76, opacity: copy}}><Wordmark small/></div>
    </AbsoluteFill>;
};

const Constellation: React.FC = () => {
    const frame = useCurrentFrame();
    const inAmount = reveal(frame, 10, 70);
    const copy = reveal(frame, 96, 136);
    const drift = Math.sin(frame / 90) * 9;
    return <AbsoluteFill>
        <OrbitField accent="#84e4d0" grid={false}/>
        <div style={{position: 'absolute', left: 108, top: 84}}><Eyebrow>07 / ONE LIBRARY</Eyebrow></div>
        <div style={{position: 'absolute', left: 108, top: 176, opacity: copy}}>
            <Title size={84}>一个界面，</Title><Title at={23} size={84} color={MINT}>接住整个片库。</Title>
        </div>
        <Beam x={500} y={610} width={580} rotate={-23} delay={30}/>
        <Beam x={1060} y={606} width={420} rotate={19} color={BLUE} delay={55}/>
        <Beam x={710} y={825} width={440} rotate={-8} color="#d7b5ff" delay={80}/>
        <Node x={1070} y={590} color={MINT} delay={4}/><Node x={1480} y={726} color={BLUE} delay={28}/><Node x={1120} y={820} color="#d7b5ff" delay={48}/>
        <div style={{position: 'absolute', left: 116, top: 456, opacity: inAmount,
            transform: `translate(${(1 - inAmount) * -100}px, ${(1 - inAmount) * 42}px) rotate(-5deg)`}}>
            <Screen width={770}><Film name="browse" start={5.4}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 780, top: 420, opacity: inAmount,
            transform: `translateY(${(1 - inAmount) * 65}px) rotate(1deg)`}}>
            <Screen width={820}><Film name="detail" start={5.6}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 1190, top: 650, opacity: inAmount,
            transform: `translate(${(1 - inAmount) * 120}px, ${(1 - inAmount) * 35}px) rotate(5deg)`}}>
            <Screen width={700}><Film name="playback" start={5.2}/></Screen>
        </div>
        <div style={{position: 'absolute', left: 108, bottom: 66, display: 'flex', gap: 28, opacity: copy}}>
            <Corner label="DISCOVER" value="发现"/><Corner label="DETAIL" value="深入"/><Corner label="PLAY" value="沉浸"/>
        </div>
    </AbsoluteFill>;
};

const Finale: React.FC = () => {
    const frame = useCurrentFrame();
    const out = reveal(frame, 0, 110, 0, 1, SMOOTH);
    const title = reveal(frame, 98, 145);
    const mark = reveal(frame, 188, 260);
    return <AbsoluteFill>
        <OrbitField accent="#8ae9d8"/>
        <div style={{position: 'absolute', inset: 0, opacity: 1 - out, transform: `scale(${1 + out * .1})`}}>
            <div style={{position: 'absolute', left: 120, top: 190, transform: 'rotate(-4deg)'}}><Screen width={860}><Film name="browse" start={8}/></Screen></div>
            <div style={{position: 'absolute', left: 920, top: 270, transform: 'rotate(5deg)'}}><Screen width={880}><Film name="playback" start={8}/></Screen></div>
            <div style={{position: 'absolute', left: 126, top: 92, opacity: title}}><Eyebrow>THE NEXT EPISODE IS YOURS</Eyebrow><Title at={15} size={86}>找到想看的，</Title><Title at={42} size={86} color={MINT}>然后坐下。</Title></div>
        </div>
        <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', opacity: mark}}>
            <Eyebrow style={{marginBottom: 26, letterSpacing: '.2em'}}>为大屏而生 · ANDROID TV</Eyebrow>
            <div style={{...textStyle, fontSize: 178, letterSpacing: '-.075em',
                background: 'linear-gradient(110deg,#f7fafb 16%,#a5f3de 60%,#a6c8ff 92%)', WebkitBackgroundClip: 'text', color: 'transparent'}}>
                TV · JetStream
            </div>
            <div style={{fontFamily: FONT, color: '#82939c', fontSize: 20, letterSpacing: '.18em', marginTop: 28}}>ONE REMOTE · MANY WORLDS</div>
        </AbsoluteFill>
        <div style={{position: 'absolute', left: 108, right: 108, bottom: 48, display: 'flex', justifyContent: 'space-between',
            fontFamily: FONT, fontSize: 15, color: '#71818a', opacity: mark}}>
            <span>X20 实机录制 · 60 FPS 合成</span><span>演示画面 © Blender Foundation / Blender Studio · CC BY</span>
        </div>
    </AbsoluteFill>;
};

export const OrbitPromo: React.FC = () => (
    <AbsoluteFill style={{background: '#070a0d', color: WHITE, fontFamily: FONT}}>
        <Fonts/>
        <Sequence from={0} durationInFrames={360}><Intro/></Sequence>
        <Sequence from={360} durationInFrames={480}><Discover/></Sequence>
        <Sequence from={840} durationInFrames={480}><Detail/></Sequence>
        <Sequence from={1320} durationInFrames={720}><Playback/></Sequence>
        <Sequence from={2040} durationInFrames={480}><Calendar/></Sequence>
        <Sequence from={2520} durationInFrames={420}><Theme/></Sequence>
        <Sequence from={2940} durationInFrames={420}><Constellation/></Sequence>
        <Sequence from={3360} durationInFrames={480}><Finale/></Sequence>
        <Audio src={staticFile('score.wav')}/>
    </AbsoluteFill>
);
