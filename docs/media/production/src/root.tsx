import React from 'react';
import {Composition} from 'remotion';
import {Promo} from './video';
import {OrbitPromo} from './orbit';

export const Root: React.FC = () => (
    <>
        <Composition id="JetStream" component={Promo} durationInFrames={4080} fps={60} width={1920} height={1080}/>
        <Composition id="Orbit" component={OrbitPromo} durationInFrames={3840} fps={60} width={1920} height={1080}/>
    </>
);
