"use strict";

const video = document.getElementById("video");
const playButton = document.getElementById("play");
const soundButton = document.getElementById("sound");
const download = document.getElementById("download");
const status = document.getElementById("status");
const qualityButtons = Array.from(document.querySelectorAll("[data-quality]"));
let quality = "1080p60";
let pendingResume = null;

function updateSound() {
    const audible = !video.muted && video.volume > 0;
    soundButton.textContent = audible ? "静音" : "开启声音";
    soundButton.setAttribute("aria-pressed", String(audible));
}

async function play() {
    try {
        await video.play();
        playButton.hidden = true;
    } catch (error) {
        if (error.name === "NotSupportedError") showMediaError();
        else if (error.name !== "AbortError") playButton.hidden = false;
    }
}

playButton.addEventListener("click", () => {
    video.muted = false;
    video.volume = video.volume || 1;
    play();
});
soundButton.addEventListener("click", () => {
    video.muted = !video.muted && video.volume > 0;
    if (!video.muted && video.volume === 0) video.volume = 1;
    updateSound();
    if (video.paused) play();
});
video.addEventListener("volumechange", updateSound);
video.addEventListener("playing", () => { playButton.hidden = true; });
video.addEventListener("loadedmetadata", () => {
    const resume = pendingResume;
    if (!resume) return;
    pendingResume = null;
    video.currentTime = Math.min(resume.time, Math.max(0, video.duration - 0.1));
    if (resume.playing) play();
});
function showMediaError() {
    status.textContent = "视频暂时无法播放，请切换画质，或点「下载视频」直接打开。";
    status.hidden = false;
    playButton.hidden = true;
}
video.addEventListener("error", showMediaError);
video.querySelectorAll("source").forEach(source => source.addEventListener("error", showMediaError));
qualityButtons.forEach(button => button.addEventListener("click", () => {
    const selected = button.dataset.quality;
    if (selected === quality) return;
    const time = pendingResume ? pendingResume.time : video.currentTime;
    const playing = pendingResume ? pendingResume.playing : !video.paused;
    pendingResume = { time, playing };
    quality = selected;
    video.autoplay = false;
    video.src = `/v3.0-x20/TV-JetStream-X20-${quality}.mp4`;
    download.href = video.src;
    status.hidden = true;
    qualityButtons.forEach(option => option.setAttribute("aria-pressed", String(option === button)));
    video.load();
}));

updateSound();
play();
