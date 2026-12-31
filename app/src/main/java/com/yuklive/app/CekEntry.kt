package com.yuklive.app

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CekEntry {
    fun ndi(): com.yuklive.app.video.ndi.NdiHub
    fun overlay(): com.yuklive.app.overlay.OverlayRepository
    fun engine(): com.yuklive.app.stream.StreamEngine
    fun decks(): com.yuklive.app.video.deck.DeckStore
    fun projects(): com.yuklive.app.core.project.ProjectManager
    fun calls(): com.yuklive.app.video.call.CallHub
    fun remote(): com.yuklive.app.stream.RemoteControl
    fun mixer(): com.yuklive.app.audio.AudioMixer
    fun camera(): com.yuklive.app.video.CameraController
    fun music(): com.yuklive.app.audio.MusicPlayer
    fun settings(): com.yuklive.app.core.settings.SettingsRepository
    fun subtitle(): com.yuklive.app.subtitle.SubtitleRepository
    fun speech(): com.yuklive.app.subtitle.SubtitleEngine
    fun network(): com.yuklive.app.video.network.NetworkInputHub
    fun uvc(): com.yuklive.app.video.UvcVideoSource
    fun builtIn(): com.yuklive.app.ai.BuiltInAi
    fun youtube(): com.yuklive.app.core.youtube.YouTubeApi
    fun tes(): com.yuklive.app.core.diagnostics.ConnectionTest
    fun tujuan(): com.yuklive.app.core.destination.DestinationRepository
    fun license(): com.yuklive.app.core.license.LicenseManager
    fun tester(): com.yuklive.app.core.device.DeviceTester
    fun radio(): com.yuklive.app.audio.radio.RadioHub
    fun browser(): com.yuklive.app.audio.radio.RadioBrowser
    fun recordings(): com.yuklive.app.stream.RecordingStore
    fun phoneServer(): com.yuklive.app.video.phone.PhoneCameraServer
}
