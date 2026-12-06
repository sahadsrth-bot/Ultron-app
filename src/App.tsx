import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Cpu,
  Database,
  Coins,
  BellRing,
  Send,
  Layers,
  Sparkles,
  ShieldCheck,
  Terminal,
  Volume2,
  Square,
  Loader2,
  AudioLines,
  MousePointerClick,
} from 'lucide-react';

interface ModuleSpec {
  id: number;
  title: string;
  file: string;
  detail: string;
  icon: React.ReactNode;
}

interface GeminiVoiceOption {
  name: string;
  tone: string;
  category: 'Firm & Clear' | 'Warm & Smooth' | 'Bright & Lively' | 'Deep & Textured';
}

const GEMINI_VOICES: GeminiVoiceOption[] = [
  { name: 'Zephyr', tone: 'Bright', category: 'Bright & Lively' },
  { name: 'Puck', tone: 'Upbeat', category: 'Bright & Lively' },
  { name: 'Charon', tone: 'Informative', category: 'Firm & Clear' },
  { name: 'Kore', tone: 'Firm', category: 'Firm & Clear' },
  { name: 'Fenrir', tone: 'Excitable', category: 'Bright & Lively' },
  { name: 'Leda', tone: 'Youthful', category: 'Bright & Lively' },
  { name: 'Orus', tone: 'Firm', category: 'Firm & Clear' },
  { name: 'Aoede', tone: 'Breezy', category: 'Warm & Smooth' },
  { name: 'Callirrhoe', tone: 'Easy-going', category: 'Warm & Smooth' },
  { name: 'Autonoe', tone: 'Bright', category: 'Bright & Lively' },
  { name: 'Enceladus', tone: 'Breathy', category: 'Deep & Textured' },
  { name: 'Iapetus', tone: 'Clear', category: 'Firm & Clear' },
  { name: 'Umbriel', tone: 'Easy-going', category: 'Warm & Smooth' },
  { name: 'Algieba', tone: 'Smooth', category: 'Warm & Smooth' },
  { name: 'Despina', tone: 'Smooth', category: 'Warm & Smooth' },
  { name: 'Erinome', tone: 'Clear', category: 'Firm & Clear' },
  { name: 'Algenib', tone: 'Gravelly', category: 'Deep & Textured' },
  { name: 'Rasalgethi', tone: 'Informative', category: 'Firm & Clear' },
  { name: 'Laomedeia', tone: 'Upbeat', category: 'Bright & Lively' },
  { name: 'Achernar', tone: 'Soft', category: 'Warm & Smooth' },
  { name: 'Alnilam', tone: 'Firm', category: 'Firm & Clear' },
  { name: 'Schedar', tone: 'Even', category: 'Deep & Textured' },
  { name: 'Gacrux', tone: 'Mature', category: 'Deep & Textured' },
  { name: 'Pulcherrima', tone: 'Forward', category: 'Firm & Clear' },
  { name: 'Achird', tone: 'Friendly', category: 'Warm & Smooth' },
  { name: 'Zubenelgenubi', tone: 'Casual', category: 'Deep & Textured' },
  { name: 'Vindemiatrix', tone: 'Gentle', category: 'Warm & Smooth' },
  { name: 'Sadachbia', tone: 'Lively', category: 'Bright & Lively' },
  { name: 'Sadaltager', tone: 'Knowledgeable', category: 'Firm & Clear' },
  { name: 'Sulafat', tone: 'Warm', category: 'Warm & Smooth' },
];

const VOICE_CATEGORIES = [
  'All',
  'Firm & Clear',
  'Warm & Smooth',
  'Bright & Lively',
  'Deep & Textured',
] as const;

const SAMPLE_PROMPTS = [
  {
    label: 'EN Tactical',
    text: 'Ultron neural voice online. All tactical systems and telemetry modules are operational.',
    style: 'Sharp, confident tactical AI assistant',
  },
  {
    label: 'Hindi',
    text: 'अल्ट्रॉन जेमिनी वॉइस सिस्टम सक्रिय है। सभी मुख्य मॉड्यूल तैयार हैं।',
    style: 'Clear, natural Hindi AI voice',
  },
  {
    label: 'Gujarati',
    text: 'અલ્ટ્રોન જેમિની વોઇસ સિસ્ટમ સક્રિય છે. બધા મુખ્ય મોડ્યુલ તૈયાર છે.',
    style: 'Clear, natural Gujarati AI voice',
  },
];

interface LanguageRecommendation {
  langCode: 'EN' | 'HI' | 'GU';
  language: string;
  bestVoice: string;
  runnersUp: string[];
  reason: string;
  sampleIndex: number;
}

const LANGUAGE_RECOMMENDATIONS: LanguageRecommendation[] = [
  {
    langCode: 'EN',
    language: 'English',
    bestVoice: 'Charon',
    runnersUp: ['Kore', 'Fenrir'],
    reason: 'Crisp, informative tactical AI cadence with clean authority.',
    sampleIndex: 0,
  },
  {
    langCode: 'HI',
    language: 'Hindi',
    bestVoice: 'Orus',
    runnersUp: ['Sadaltager', 'Sulafat'],
    reason: 'Firm, clear Devanagari articulation for natural Hindi replies.',
    sampleIndex: 1,
  },
  {
    langCode: 'GU',
    language: 'Gujarati',
    bestVoice: 'Sadaltager',
    runnersUp: ['Sulafat', 'Iapetus'],
    reason: 'Balanced, clear pacing suited for Gujarati syllables & tone.',
    sampleIndex: 2,
  },
];

const RECOMMENDED_BADGES: Record<string, string[]> = {
  Charon: ['BEST EN'],
  Kore: ['EN'],
  Fenrir: ['EN'],
  Orus: ['BEST HI'],
  Sadaltager: ['BEST GU', 'HI'],
  Sulafat: ['HI', 'GU'],
  Iapetus: ['GU'],
};

const MODULES: ModuleSpec[] = [
  {
    id: 1,
    title: 'Holographic Live Wallpaper',
    file: 'app/src/main/java/com/ultron/ai/service/UltronWallpaperService.kt',
    detail: 'Renders res/raw/ai_core.json on #000000 AMOLED black at 1.0x idle / 2.2x active speed with golden touch ripples.',
    icon: <Sparkles className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 2,
    title: 'Universal Floating Small-Window HUD',
    file: 'app/src/main/java/com/ultron/ai/service/UltronOverlayService.kt',
    detail: 'Draggable orb with CMD, VIEW & CHAT small windows over any screen—run voice or typed commands and reply in Mini Messenger anytime.',
    icon: <Layers className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 3,
    title: 'Gemini Neural Voice Core (30 Voices)',
    file: 'app/src/main/java/com/ultron/ai/voice/GeminiTtsClient.kt',
    detail: 'All 30 prebuilt Gemini TTS voices (EN / HI / GU auto-routing) using the encrypted Gemini key with WAV/PCM playback.',
    icon: <AudioLines className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 4,
    title: 'Ultron AI Brain (Gemini Flash)',
    file: 'app/src/main/java/com/ultron/ai/ai/GeminiClient.kt',
    detail: 'Function calling REST client using keys stored securely in EncryptedSharedPreferences with Google Search & Screen Vision.',
    icon: <Cpu className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 5,
    title: 'Persistent Room Memory Core',
    file: 'app/src/main/java/com/ultron/ai/data/local/UltronDatabase.kt',
    detail: 'Stores 12-turn conversation context + MemoryFact records via save_memory() & recall_memories() with dedicated Memory tab.',
    icon: <Database className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 6,
    title: 'DigiGold 24K Portfolio Tracker',
    file: 'app/src/main/java/com/ultron/ai/data/remote/DigiGoldRepository.kt',
    detail: 'Fetches live 24K INR/gram spot rates from keyless public REST APIs and computes portfolio valuation.',
    icon: <Coins className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 7,
    title: 'All-App Notification & Chat Telemetry',
    file: 'app/src/main/java/com/ultron/ai/service/UltronNotificationListenerService.kt',
    detail: 'Captures UPI & bank balances (GPay, PhonePe, Paytm, FamPay, SMS) and caches RemoteInput actions across all messaging apps for silent replies anytime.',
    icon: <BellRing className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 8,
    title: 'Universal Voice UPI Payment Launcher',
    file: 'app/src/main/java/com/ultron/ai/payments/UpiPaymentLauncher.kt',
    detail: 'Resolves saved contacts and dispatches upi://pay intents to any installed UPI app (GPay, PhonePe, Paytm, BHIM, FamPay, CRED, Amazon Pay, or chooser) in small-window mode.',
    icon: <Send className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 9,
    title: 'Small-Window Touch & Play Store Agent',
    file: 'app/src/main/java/com/ultron/ai/service/UltronAccessibilityService.kt',
    detail: 'Launches apps, Maps, Play Store searches, and chats in small pop-up windows by default, reads live UI trees + screenshots, and dispatches physical taps, swipes, and typing.',
    icon: <MousePointerClick className="w-5 h-5 text-[#FFB300]" />,
  },
];

interface Ripple {
  id: number;
  x: number;
  y: number;
}

export default function App() {
  const [activeMode, setActiveMode] = useState<'IDLE' | 'LISTENING' | 'SPEAKING'>('IDLE');
  const [ripples, setRipples] = useState<Ripple[]>([]);
  const nextRippleId = useRef(1);

  const [selectedVoice, setSelectedVoice] = useState<string>('Charon');
  const [selectedCategory, setSelectedCategory] = useState<(typeof VOICE_CATEGORIES)[number]>('All');
  const [ttsText, setTtsText] = useState<string>(SAMPLE_PROMPTS[0].text);
  const [ttsStyle, setTtsStyle] = useState<string>(SAMPLE_PROMPTS[0].style);
  const [isSynthesizing, setIsSynthesizing] = useState<boolean>(false);
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const audioRef = useRef<HTMLAudioElement | null>(null);

  useEffect(() => {
    if (ripples.length === 0) return;
    const timer = setTimeout(() => {
      setRipples((prev) => prev.slice(1));
    }, 750);
    return () => clearTimeout(timer);
  }, [ripples]);

  useEffect(() => {
    return () => {
      if (audioRef.current) {
        audioRef.current.pause();
        audioRef.current = null;
      }
    };
  }, []);

  const filteredVoices = useMemo(() => {
    if (selectedCategory === 'All') return GEMINI_VOICES;
    return GEMINI_VOICES.filter((v) => v.category === selectedCategory);
  }, [selectedCategory]);

  const stopAudio = () => {
    if (audioRef.current) {
      audioRef.current.pause();
      audioRef.current.currentTime = 0;
      audioRef.current = null;
    }
    if (activeMode === 'SPEAKING') {
      setActiveMode('IDLE');
    }
  };

  const speakWithVoice = async (voiceName: string, textOverride?: string, styleOverride?: string) => {
    const textToSpeak = (textOverride ?? ttsText).trim();
    if (!textToSpeak) return;

    stopAudio();
    setVoiceError(null);
    setSelectedVoice(voiceName);
    setIsSynthesizing(true);
    setActiveMode('LISTENING');

    try {
      const res = await fetch('/api/tts', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          text: textToSpeak,
          voiceName,
          style: (styleOverride ?? ttsStyle).trim() || undefined,
        }),
      });

      const data = await res.json();
      if (!res.ok) {
        throw new Error(data?.error || `TTS failed (${res.status})`);
      }

      const audio = new Audio(`data:${data.mimeType || 'audio/wav'};base64,${data.audioBase64}`);
      audioRef.current = audio;
      audio.onended = () => {
        audioRef.current = null;
        setActiveMode('IDLE');
      };
      audio.onerror = () => {
        audioRef.current = null;
        setActiveMode('IDLE');
        setVoiceError('Audio playback failed in browser.');
      };

      setActiveMode('SPEAKING');
      await audio.play();
    } catch (err: unknown) {
      setActiveMode('IDLE');
      setVoiceError(err instanceof Error ? err.message : 'Unable to synthesize Gemini voice.');
    } finally {
      setIsSynthesizing(false);
    }
  };

  const handleCoreClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const x = e.clientX - rect.left;
    const y = e.clientY - rect.top;
    setRipples((prev) => [...prev, { id: nextRippleId.current++, x, y }]);
    if (activeMode === 'SPEAKING') {
      stopAudio();
    } else {
      setActiveMode((m) => (m === 'IDLE' ? 'LISTENING' : 'IDLE'));
    }
  };

  const activeVoiceMeta = GEMINI_VOICES.find((v) => v.name === selectedVoice) ?? GEMINI_VOICES[2];

  return (
    <div className="min-h-screen bg-black text-[#FFF8E7] font-sans selection:bg-[#FF6D00] selection:text-black">
      <div className="max-w-5xl mx-auto px-5 py-8 space-y-8">
        <header className="flex flex-col md:flex-row md:items-center md:justify-between gap-4 border-b border-[#FF6D00]/30 pb-6">
          <div>
            <div className="flex items-center gap-2 text-xs font-mono tracking-[0.25em] text-[#FFB300]">
              <ShieldCheck className="w-4 h-4 text-[#FF6D00]" />
              ANDROID KOTLIN // GEMINI 3.8 FLASH LITE TTS // 30 VOICES
            </div>
            <h1 className="text-3xl font-bold tracking-wider text-white mt-1 font-mono">
              ULTRON <span className="text-[#FF6D00]">AI CORE</span>
            </h1>
            <p className="text-sm text-[#A89882] mt-1">
              Default Android Home Launcher + Jetpack Compose Material 3 AI Core with all 30 Gemini neural voices.
            </p>
          </div>

          <div className="flex items-center gap-3 bg-[#0A0908] border border-[#FF6D00]/40 rounded-lg px-4 py-2.5 font-mono text-xs">
            <Terminal className="w-4 h-4 text-[#FFB300]" />
            <span className="text-[#FFB300]">./gradlew assembleDebug</span>
          </div>
        </header>

        <div className="flex flex-wrap gap-2 font-mono text-[11px]">
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300]">
            VOICE: {selectedVoice.toUpperCase()} ({activeVoiceMeta.tone.toUpperCase()})
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FF6D00]/50 text-[#FF6D00]">
            GEMINI VOICES: 30 PREBUILT
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300]">
            LANG ROUTING: EN / HI / GU
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FF6D00]/50 text-[#FF6D00]">
            TOUCH AGENT: ACCESSIBILITY + GESTURES
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300]">
            DOCK: PHONE • MESSAGES • UPI PAY • CODM • CAMERA
          </span>
        </div>

        <section className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-center">
          <div className="lg:col-span-5 flex flex-col items-center justify-center bg-[#050404] border border-[#FF6D00]/35 rounded-2xl p-6">
            <div
              onClick={handleCoreClick}
              className="relative w-56 h-56 rounded-full flex items-center justify-center cursor-pointer overflow-hidden select-none"
              title="Tap to toggle 1.0x / 2.2x speed & golden ripple"
            >
              <div
                className={`absolute inset-2 rounded-full border-4 border-dashed border-[#FF6D00] transition-transform ${
                  activeMode !== 'IDLE' ? 'animate-[spin_1.8s_linear_infinite]' : 'animate-[spin_4s_linear_infinite]'
                }`}
              />
              <div
                className={`absolute inset-7 rounded-full border-2 border-dotted border-[#FFB300] ${
                  activeMode !== 'IDLE'
                    ? 'animate-[spin_1.4s_linear_infinite_reverse]'
                    : 'animate-[spin_3.2s_linear_infinite_reverse]'
                }`}
              />
              <div className="w-20 h-20 rounded-full bg-gradient-to-br from-[#FFD54F] via-[#FFB300] to-[#FF6D00] shadow-[0_0_45px_rgba(255,109,0,0.75)] flex items-center justify-center">
                <div className="w-9 h-9 rounded-full bg-[#FFF8E7]/90" />
              </div>

              {ripples.map((r) => (
                <span
                  key={r.id}
                  style={{ left: r.x, top: r.y }}
                  className="absolute -translate-x-1/2 -translate-y-1/2 w-24 h-24 rounded-full border-2 border-[#FFB300] animate-ping pointer-events-none"
                />
              ))}
            </div>

            <div className="mt-4 text-center font-mono">
              <div className="text-xs tracking-widest text-[#FFB300]">
                CORE SPEED: {activeMode !== 'IDLE' ? `2.2x ${activeMode}` : '1.0x IDLE'}
              </div>
              <div className="text-[11px] text-[#A89882] mt-1">
                Tap core to preview ripple or tap any Gemini voice below to speak
              </div>
            </div>
          </div>

          <div className="lg:col-span-7 grid grid-cols-1 sm:grid-cols-2 gap-3">
            {MODULES.map((mod) => (
              <div
                key={mod.id}
                className="bg-[#0A0908] border border-[#FF6D00]/30 hover:border-[#FFB300]/70 transition-colors rounded-xl p-4"
              >
                <div className="flex items-center gap-2.5">
                  {mod.icon}
                  <h2 className="font-mono text-sm font-semibold text-[#FFB300]">
                    0{mod.id}. {mod.title}
                  </h2>
                </div>
                <p className="text-xs text-[#A89882] mt-2 leading-relaxed">{mod.detail}</p>
                <div className="mt-2.5 text-[10px] font-mono text-[#FF6D00]/90 truncate">
                  {mod.file}
                </div>
              </div>
            ))}
          </div>
        </section>

        {/* Interactive Gemini Voices Studio (All 30 Voices) */}
        <section className="bg-[#050404] border border-[#FF6D00]/35 rounded-2xl p-6 space-y-5">
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 border-b border-[#FF6D00]/20 pb-4">
            <div>
              <div className="flex items-center gap-2 font-mono text-xs tracking-widest text-[#FFB300]">
                <AudioLines className="w-4 h-4 text-[#FF6D00]" />
                GEMINI 3.8 FLASH LITE TTS // ALL 30 VOICES
              </div>
              <h2 className="text-lg font-bold text-white font-mono mt-1">
                Gemini Neural Voice Studio
              </h2>
            </div>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => speakWithVoice(selectedVoice)}
                disabled={isSynthesizing || !ttsText.trim()}
                className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-[#FF6D00] hover:bg-[#FFB300] disabled:opacity-50 text-black font-mono text-xs font-bold transition-colors cursor-pointer"
              >
                {isSynthesizing ? (
                  <Loader2 className="w-4 h-4 animate-spin" />
                ) : (
                  <Volume2 className="w-4 h-4" />
                )}
                {isSynthesizing ? 'SYNTHESIZING...' : `SPEAK (${selectedVoice.toUpperCase()})`}
              </button>
              {activeMode === 'SPEAKING' && (
                <button
                  type="button"
                  onClick={stopAudio}
                  className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300] font-mono text-xs cursor-pointer"
                >
                  <Square className="w-3.5 h-3.5" />
                  STOP
                </button>
              )}
            </div>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-12 gap-4">
            <div className="md:col-span-8 space-y-2">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="text-[11px] font-mono text-[#A89882]">
                  SPEECH PROMPT
                </label>
                <div className="flex flex-wrap gap-1.5">
                  {SAMPLE_PROMPTS.map((sample) => (
                    <button
                      key={sample.label}
                      type="button"
                      onClick={() => {
                        setTtsText(sample.text);
                        setTtsStyle(sample.style);
                      }}
                      className="px-2.5 py-1 rounded bg-[#0A0908] border border-[#FF6D00]/35 hover:border-[#FFB300] text-[10px] font-mono text-[#FFB300] cursor-pointer"
                    >
                      {sample.label}
                    </button>
                  ))}
                </div>
              </div>
              <textarea
                rows={2}
                value={ttsText}
                onChange={(e) => setTtsText(e.target.value)}
                placeholder="Enter text in English, Hindi, or Gujarati for Gemini TTS..."
                className="w-full rounded-xl bg-[#0A0908] border border-[#FF6D00]/35 focus:border-[#FFB300] focus:outline-none px-3.5 py-2.5 text-sm text-[#FFF8E7]"
              />
            </div>

            <div className="md:col-span-4 space-y-2">
              <label className="block text-[11px] font-mono text-[#A89882]">
                DELIVERY STYLE (OPTIONAL)
              </label>
              <input
                type="text"
                value={ttsStyle}
                onChange={(e) => setTtsStyle(e.target.value)}
                placeholder="e.g. Sharp, calm tactical AI"
                className="w-full rounded-xl bg-[#0A0908] border border-[#FF6D00]/35 focus:border-[#FFB300] focus:outline-none px-3.5 py-2.5 text-sm text-[#FFF8E7]"
              />
              <div className="text-[11px] font-mono text-[#A89882]">
                Active: <span className="text-[#FFB300]">{selectedVoice}</span> • {activeVoiceMeta.tone}
              </div>
            </div>
          </div>

          {voiceError && (
            <div className="rounded-lg bg-[#1A0805] border border-[#FF6D00]/60 px-3.5 py-2.5 text-xs font-mono text-[#FFB300]">
              {voiceError}
            </div>
          )}

          {/* Recommended Voices for English, Hindi & Gujarati */}
          <div className="space-y-2.5">
            <div className="text-[11px] font-mono tracking-wider text-[#FFB300]">
              RECOMMENDED VOICES BY LANGUAGE (EN / HI / GU)
            </div>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
              {LANGUAGE_RECOMMENDATIONS.map((rec) => {
                const sample = SAMPLE_PROMPTS[rec.sampleIndex];
                const isBestActive = selectedVoice === rec.bestVoice;
                return (
                  <div
                    key={rec.langCode}
                    className={`rounded-xl p-3.5 border transition-colors ${
                      isBestActive
                        ? 'bg-[#1A0F00] border-[#FFB300]'
                        : 'bg-[#0A0908] border-[#FF6D00]/30'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-xs font-bold text-[#FFB300]">
                        {rec.langCode} // {rec.language.toUpperCase()}
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          setTtsText(sample.text);
                          setTtsStyle(sample.style);
                          speakWithVoice(rec.bestVoice, sample.text, sample.style);
                        }}
                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-[#FF6D00] hover:bg-[#FFB300] text-black font-mono text-[10px] font-bold cursor-pointer"
                      >
                        <Volume2 className="w-3 h-3" />
                        BEST: {rec.bestVoice}
                      </button>
                    </div>
                    <p className="text-[11px] text-[#A89882] mt-2 leading-relaxed">
                      {rec.reason}
                    </p>
                    <div className="flex flex-wrap items-center gap-1.5 mt-2.5">
                      <span className="text-[10px] font-mono text-[#A89882]">ALSO:</span>
                      {rec.runnersUp.map((alt) => (
                        <button
                          key={alt}
                          type="button"
                          onClick={() => {
                            setTtsText(sample.text);
                            setTtsStyle(sample.style);
                            speakWithVoice(alt, sample.text, sample.style);
                          }}
                          className={`px-2 py-0.5 rounded border font-mono text-[10px] cursor-pointer ${
                            selectedVoice === alt
                              ? 'bg-[#FF6D00]/20 border-[#FFB300] text-[#FFB300]'
                              : 'bg-black border-[#FF6D00]/30 text-[#FFF8E7] hover:border-[#FFB300]'
                          }`}
                        >
                          {alt}
                        </button>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          <div className="flex flex-wrap gap-2">
            {VOICE_CATEGORIES.map((cat) => {
              const isSelected = selectedCategory === cat;
              return (
                <button
                  key={cat}
                  type="button"
                  onClick={() => setSelectedCategory(cat)}
                  className={`px-3 py-1.5 rounded-lg font-mono text-xs border transition-colors cursor-pointer ${
                    isSelected
                      ? 'bg-[#FF6D00] text-black border-[#FF6D00] font-bold'
                      : 'bg-[#0A0908] text-[#A89882] border-[#FF6D00]/25 hover:border-[#FFB300]/60'
                  }`}
                >
                  {cat}
                </button>
              );
            })}
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-5 gap-2.5">
            {filteredVoices.map((voice) => {
              const isSelected = selectedVoice === voice.name;
              const recTags = RECOMMENDED_BADGES[voice.name];
              return (
                <button
                  key={voice.name}
                  type="button"
                  onClick={() => speakWithVoice(voice.name)}
                  className={`text-left rounded-xl p-3 border transition-all cursor-pointer ${
                    isSelected
                      ? 'bg-[#1A0F00] border-[#FFB300] shadow-[0_0_16px_rgba(255,179,0,0.22)]'
                      : 'bg-[#0A0908] border-[#FF6D00]/25 hover:border-[#FFB300]/60'
                  }`}
                >
                  <div className="flex items-center justify-between gap-1">
                    <span className="font-mono text-xs font-bold text-[#FFF8E7] truncate">
                      {voice.name}
                    </span>
                    <Volume2
                      className={`w-3.5 h-3.5 shrink-0 ${
                        isSelected ? 'text-[#FFB300]' : 'text-[#FF6D00]/70'
                      }`}
                    />
                  </div>
                  <div className="mt-1 flex items-center justify-between gap-1">
                    <span className="font-mono text-[10px] text-[#FFB300]/90">
                      {voice.tone}
                    </span>
                    {recTags && (
                      <span className="font-mono text-[9px] px-1.5 py-0.5 rounded bg-[#FF6D00]/20 text-[#FFB300] border border-[#FF6D00]/40">
                        {recTags[0]}
                      </span>
                    )}
                  </div>
                  <div className="mt-0.5 text-[10px] text-[#A89882] truncate">
                    {voice.category}
                  </div>
                </button>
              );
            })}
          </div>
        </section>

        <footer className="bg-[#0A0908] border border-[#FFB300]/25 rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs font-mono text-[#A89882]">
          <span>CI Workflow: .github/workflows/build.yml (JDK 17 Temurin → app-debug.apk)</span>
          <span className="text-[#FFB300]">Package: com.ultron.ai</span>
        </footer>
      </div>
    </div>
  );
}
