import React from 'react';
import {Composition} from 'remotion';
import {Promo} from './video';

export const Root: React.FC = () => (
    <Composition id="JetStream" component={Promo} durationInFrames={4080} fps={60} width={1920} height={1080}/>
);
