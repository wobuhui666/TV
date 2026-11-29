import React from 'react';
import {
    AbsoluteFill, Audio, Easing, Freeze, OffthreadVideo, Sequence,
    continueRender, delayRender, interpolate, staticFile, useCurrentFrame,
} from 'remotion';

const FONT = 'Inter, MiSans, sans-serif';
const WHITE = '#f4f5f7';
const CYAN = '#a6e9e0';
const OUT = Easing.bezier(0.16, 1, 0.3, 1);
const SOFT = Easing.bezier(0.65, 0, 0.35, 1);
const clamp = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'} as const;
const ramp = (f: number, a: number, b: number, x = 0, y = 1, easing = OUT) =>
    interpolate(f, [a, b], [x, y], {...clamp, easing});

if (typeof document !== 'undefined') {
    const handle = delayRender('Load the production fonts');
    const style = document.createElement('style');
    style.textContent = `
        @font-face{font-family:MiSans;src:url('${staticFile('fonts/misans_semibold.ttf')}');font-weight:600}
        @font-face{font-family:MiSans;src:url('${staticFile('fonts/misans_regular.ttf')}');font-weight:400}
        @font-face{font-family:Inter;src:url('${staticFile('fonts/InterDisplay-SemiBold.woff2')}');font-weight:600}
        @font-face{font-family:Inter;src:url('${staticFile('fonts/InterDisplay-Medium.woff2')}');font-weight:400}
    `;
    document.head.appendChild(style);
    Promise.all([document.fonts.load('600 80px MiSans', '把期待放进日历'),
        document.fonts.load('400 32px MiSans', '为每一次打开'),
        document.fonts.load('600 120px Inter', 'JetStream')]).then(() => continueRender(handle));
}

const Film: React.FC<{name: string; start?: number; style?: React.CSSProperties}> = ({name, start = 0, style}) => (
    <OffthreadVideo src={staticFile(`clips/${name}.mp4`)} startFrom={Math.round(start * 60)} muted
        style={{width: '100%', height: '100%', objectFit: 'cover', display: 'block', ...style}}/>
);

const Stage: React.FC<{tone?: string}> = ({tone = '#23443f'}) => {
    const f = useCurrentFrame();
    return <AbsoluteFill style={{background: '#07090b', overflow: 'hidden'}}>
        <div style={{position: 'absolute', width: 1400, height: 1000, borderRadius: '50%', left: 800, top: 180,
            background: `radial-gradient(ellipse, ${tone}66, transparent 68%)`,
            transform: `translateX(${Math.sin(f / 240) * 35}px)`}}/>
        <div style={{position: 'absolute', left: 0, right: 0, bottom: 0, height: 280,
            background: 'linear-gradient(transparent,#0008)'}}/>
    </AbsoluteFill>;
};

const Type: React.FC<{children: React.ReactNode; at?: number; size?: number; color?: string; style?: React.CSSProperties}> =
({children, at = 0, size = 100, color = WHITE, style}) => {
    const f = useCurrentFrame();
    const enter = ramp(f, at, at + 45);
    return <div style={{fontFamily: FONT, fontSize: size, fontWeight: 600, lineHeight: 1.14, letterSpacing: '-0.055em',
        color, opacity: enter, transform: `translateY(${(1 - enter) * 32}px)`, ...style}}>{children}</div>;
};

const Label: React.FC<{children: React.ReactNode; style?: React.CSSProperties}> = ({children, style}) => (
    <div style={{fontFamily: FONT, fontSize: 22, fontWeight: 400, color: '#a4aeb5', letterSpacing: '0.13em', ...style}}>{children}</div>
);

const Screen: React.FC<{children: React.ReactNode; width?: number; style?: React.CSSProperties}> = ({children, width = 1360, style}) => (
    <div style={{width, aspectRatio: '16/9', padding: 7, borderRadius: 21,
        background: 'linear-gradient(150deg,#8a939b90,#30394044 38%,#171e2455)',
        boxShadow: '0 65px 110px #000b, 0 0 0 1px #ffffff18', ...style}}>
        <div style={{width: '100%', height: '100%', overflow: 'hidden', borderRadius: 14, background: '#050505', position: 'relative'}}>{children}</div>
    </div>
);

const Brand: React.FC<{small?: boolean}> = ({small = false}) => (
    <div style={{fontFamily: FONT, fontSize: small ? 28 : 42, fontWeight: 600, letterSpacing: '-0.035em', color: WHITE}}>
        TV <span style={{color: '#738b90', padding: '0 .12em'}}>·</span> JetStream
    </div>
);

const Intro: React.FC = () => {
    const f = useCurrentFrame();
    const screenIn = ramp(f, 186, 300);
    return <AbsoluteFill style={{background: '#07090b'}}>
        <Stage/>
        <div style={{position: 'absolute', top: 96, left: 116, opacity: ramp(f, 8, 45)}}><Brand small/></div>
        <div style={{position: 'absolute', top: 360, left: 116, opacity: 1 - ramp(f, 180, 230)}}>
            <Type at={12} size={122}>为每一次打开，</Type>
            <Type at={38} size={122} color={CYAN}>留一点期待。</Type>
        </div>
        <div style={{position: 'absolute', width: 1920, height: 1080, display: 'flex', justifyContent: 'center', alignItems: 'center',
            opacity: screenIn, transform: `translateY(${(1-screenIn)*75}px) scale(${ramp(f,186,480,0.8,1.08,SOFT)})`}}>
            <Screen width={1600}><Film name="hero"/></Screen>
        </div>
        <div style={{position:'absolute',bottom:75,left:116,opacity:1-ramp(f,180,230)}}><Label>ANDROID TV · 全新观看体验</Label></div>
    </AbsoluteFill>;
};

const Browse: React.FC = () => {
    const f = useCurrentFrame();
    return <AbsoluteFill>
        <Stage tone="#254c48"/>
        <div style={{position:'absolute',top:125,left:116}}><Label>01 / 发现</Label></div>
        <div style={{position:'absolute',top:270,left:116}}>
            <Type at={12} size={112}>好片，</Type><Type at={28} size={112} color={CYAN}>一眼就到。</Type>
            <Type at={65} size={29} style={{lineHeight:1.65,letterSpacing:0,fontWeight:400,color:'#98a5ad',marginTop:35}}>电影、动画、剧集，有序铺开。<br/>移一下焦点，遇见下一部喜欢。</Type>
        </div>
        <div style={{position:'absolute',left:725,top:250,perspective:2600,opacity:ramp(f,0,42),
            transform:`translateX(${(1-ramp(f,0,70))*120}px)`}}>
            <Screen width={1140} style={{transform:`rotateY(${ramp(f,0,540,-7,-3)}deg)`}}><Film name="browse"/></Screen>
        </div>
        <div style={{position:'absolute',bottom:88,left:116}}><Brand small/></div>
    </AbsoluteFill>;
};

const Detail: React.FC = () => {
    const f = useCurrentFrame();
    return <AbsoluteFill>
        <Stage tone="#33324d"/>
        <div style={{position:'absolute',top:80,left:116}}><Label>02 / 深入</Label></div>
        <div style={{position:'absolute',top:130,left:116,right:116,display:'flex',alignItems:'baseline',justifyContent:'space-between'}}>
            <Type size={88}>不止于一张海报。</Type>
            <Type at={25} size={26} color="#a7acb8" style={{letterSpacing:0,fontWeight:400}}>故事 · 来源 · 收藏</Type>
        </div>
        <div style={{position:'absolute',left:272,top:274,opacity:ramp(f,0,40),transform:`translateY(${(1-ramp(f,0,60))*60}px)`}}>
            <Screen width={1376}><Film name="detail"/></Screen>
        </div>
    </AbsoluteFill>;
};

const Playback: React.FC = () => {
    const f = useCurrentFrame();
    const inset = ramp(f, 240, 320);
    return <AbsoluteFill style={{background:'#050608'}}>
        <div style={{position:'absolute',inset:0,transform:`scale(${1-inset*.22}) translateY(${-inset*85}px)`,borderRadius:20,overflow:'hidden'}}>
            <Film name="playback"/>
        </div>
        <AbsoluteFill style={{background:'linear-gradient(#0008,transparent 32%,transparent 60%,#000b)',pointerEvents:'none'}}/>
        <div style={{position:'absolute',left:116,top:90,opacity:1-ramp(f,140,180)}}>
            <Label>03 / 沉浸</Label><Type at={10} size={104} style={{marginTop:26}}>好戏，此刻开始。</Type>
        </div>
        <div style={{position:'absolute',left:116,bottom:75,opacity:inset,display:'flex',alignItems:'baseline',gap:52}}>
            <Type at={250} size={65}>控制，刚刚好。</Type>
            <Label style={{letterSpacing:'.04em'}}>播放进度 · 倍速 · 字幕</Label>
        </div>
    </AbsoluteFill>;
};

const Calendar: React.FC = () => {
    const f = useCurrentFrame();
    return <AbsoluteFill>
        <Stage tone="#143b4b"/>
        <div style={{position:'absolute',left:116,top:105}}><Label>04 / 追更</Label></div>
        <div style={{position:'absolute',left:116,top:230}}>
            <Type size={105}>把期待，</Type><Type at={18} size={105} color={CYAN}>放进日历。</Type>
            <Type at={55} size={28} style={{fontWeight:400,letterSpacing:0,color:'#a2adb4',marginTop:34}}>下一集的日子，记得清清楚楚。</Type>
        </div>
        <div style={{position:'absolute',left:725,top:240,opacity:ramp(f,0,48),transform:`translateX(${ramp(f,0,75,120,0)}px)`}}>
            <Screen width={1140}><Freeze frame={36}><Film name="calendar"/></Freeze></Screen>
        </div>
        <div style={{position:'absolute',left:116,bottom:100}}><Brand small/></div>
    </AbsoluteFill>;
};

const Appearance: React.FC = () => {
    const f = useCurrentFrame();
    const reveal = ramp(f, 90, 300, 0, 1, SOFT);
    return <AbsoluteFill>
        <Stage tone="#2e3849"/>
        <div style={{position:'absolute',left:116,top:82}}><Label>05 / 随心</Label></div>
        <div style={{position:'absolute',left:116,top:138}}><Type size={88}>深与浅，都合你心意。</Type></div>
        <div style={{position:'absolute',left:272,top:280}}>
            <Screen width={1376}>
                <Film name="dark"/>
                <AbsoluteFill style={{clipPath:`inset(0 ${100-reveal*100}% 0 0)`}}><Film name="light"/></AbsoluteFill>
                {reveal>0 && reveal<1 && <div style={{position:'absolute',top:0,bottom:0,left:`${reveal*100}%`,width:2,background:'#fff9',boxShadow:'0 0 18px #ffffff70'}}/>}
            </Screen>
        </div>
    </AbsoluteFill>;
};

const Finale: React.FC = () => {
    const f = useCurrentFrame();
    const leave = ramp(f,450,510);
    return <AbsoluteFill>
        <Stage tone="#244b44"/>
        {f < 510 && <div style={{position:'absolute',inset:0,opacity:1-leave}}>
            <div style={{position:'absolute',left:110,top:100}}><Type size={88}>你的片库。你的节奏。</Type></div>
            <div style={{position:'absolute',left:-80,top:345,transform:'rotate(-4deg)'}}><Screen width={1100}><Film name="browse" start={2}/></Screen></div>
            <div style={{position:'absolute',left:980,top:310,transform:'rotate(5deg)'}}><Screen width={1080}><Film name="playback" start={3}/></Screen></div>
        </div>}
        <AbsoluteFill style={{alignItems:'center',justifyContent:'center',opacity:leave}}>
            <Label style={{marginBottom:24}}>为大屏而生</Label>
            <div style={{fontFamily:FONT,fontSize:178,fontWeight:600,letterSpacing:'-.07em',
                background:'linear-gradient(110deg,#fff 20%,#a7e5dd 64%,#9eb9df)',WebkitBackgroundClip:'text',color:'transparent'}}>TV · JetStream</div>
            <div style={{fontFamily:FONT,fontSize:29,color:'#a0adb6',letterSpacing:'.015em',marginTop:35}}>ciallo0d000721.cc.cd</div>
        </AbsoluteFill>
        <div style={{position:'absolute',left:116,right:116,bottom:48,display:'flex',justifyContent:'space-between',opacity:ramp(f,570,620),fontFamily:FONT,fontSize:16,color:'#75838d'}}>
            <span>X20 实机录制 · Android TV</span><span>演示影片 © Blender Foundation / Blender Studio · CC BY</span>
        </div>
    </AbsoluteFill>;
};

export const Promo: React.FC = () => (
    <AbsoluteFill style={{background:'#07090b',color:WHITE,fontFamily:FONT}}>
        <Sequence from={0} durationInFrames={480}><Intro/></Sequence>
        <Sequence from={480} durationInFrames={540}><Browse/></Sequence>
        <Sequence from={1020} durationInFrames={480}><Detail/></Sequence>
        <Sequence from={1500} durationInFrames={660}><Playback/></Sequence>
        <Sequence from={2160} durationInFrames={480}><Calendar/></Sequence>
        <Sequence from={2640} durationInFrames={480}><Appearance/></Sequence>
        <Sequence from={3120} durationInFrames={960}><Finale/></Sequence>
        <Audio src={staticFile('score.wav')}/>
    </AbsoluteFill>
);
