import React, { useEffect, useRef, useState } from 'react';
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
} from 'lucide-react';

interface ModuleSpec {
  id: number;
  title: string;
  file: string;
  detail: string;
  icon: React.ReactNode;
}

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
    title: 'Universal Floating Overlay',
    file: 'app/src/main/java/com/ultron/ai/service/UltronOverlayService.kt',
    detail: 'ForegroundService + TYPE_APPLICATION_OVERLAY draggable orb over games & apps with SpeechRecognizer and deep-pitch TTS.',
    icon: <Layers className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 3,
    title: 'Ultron AI Brain (Gemini 3.5 Flash Lite)',
    file: 'app/src/main/java/com/ultron/ai/ai/GeminiClient.kt',
    detail: 'Function calling REST client using user-supplied keys stored securely in EncryptedSharedPreferences.',
    icon: <Cpu className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 4,
    title: 'Persistent Room Memory Core',
    file: 'app/src/main/java/com/ultron/ai/data/local/UltronDatabase.kt',
    detail: 'Stores 12-turn conversation context + MemoryFact records via save_memory() & recall_memories() with dedicated Memory Core tab.',
    icon: <Database className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 5,
    title: 'DigiGold 24K Portfolio Tracker',
    file: 'app/src/main/java/com/ultron/ai/data/remote/DigiGoldRepository.kt',
    detail: 'Fetches live 24K INR/gram spot rates from keyless public REST APIs and computes portfolio valuation.',
    icon: <Coins className="w-5 h-5 text-[#FFB300]" />,
  },
  {
    id: 6,
    title: 'FamPay Balance Telemetry',
    file: 'app/src/main/java/com/ultron/ai/service/UltronNotificationListenerService.kt',
    detail: 'Regex extracts wallet & bank balances from com.fampay.in and SMS alerts into EncryptedSharedPreferences.',
    icon: <BellRing className="w-5 h-5 text-[#FF6D00]" />,
  },
  {
    id: 7,
    title: 'Voice UPI Payment Launcher',
    file: 'app/src/main/java/com/ultron/ai/payments/UpiPaymentLauncher.kt',
    detail: 'Resolves saved contacts and dispatches upi://pay intents to com.fampay.in with overlay pop-up or queue reminder prompts.',
    icon: <Send className="w-5 h-5 text-[#FFB300]" />,
  },
];

interface Ripple {
  id: number;
  x: number;
  y: number;
}

export default function App() {
  const [activeMode, setActiveMode] = useState<'IDLE' | 'LISTENING'>('IDLE');
  const [ripples, setRipples] = useState<Ripple[]>([]);
  const nextRippleId = useRef(1);

  useEffect(() => {
    if (ripples.length === 0) return;
    const timer = setTimeout(() => {
      setRipples((prev) => prev.slice(1));
    }, 750);
    return () => clearTimeout(timer);
  }, [ripples]);

  const handleCoreClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const x = e.clientX - rect.left;
    const y = e.clientY - rect.top;
    setRipples((prev) => [...prev, { id: nextRippleId.current++, x, y }]);
    setActiveMode((m) => (m === 'IDLE' ? 'LISTENING' : 'IDLE'));
  };

  return (
    <div className="min-h-screen bg-black text-[#FFF8E7] font-sans selection:bg-[#FF6D00] selection:text-black">
      <div className="max-w-5xl mx-auto px-5 py-8 space-y-8">
        <header className="flex flex-col md:flex-row md:items-center md:justify-between gap-4 border-b border-[#FF6D00]/30 pb-6">
          <div>
            <div className="flex items-center gap-2 text-xs font-mono tracking-[0.25em] text-[#FFB300]">
              <ShieldCheck className="w-4 h-4 text-[#FF6D00]" />
              ANDROID KOTLIN // MINSDK 26 // TARGETSDK 35
            </div>
            <h1 className="text-3xl font-bold tracking-wider text-white mt-1 font-mono">
              ULTRON <span className="text-[#FF6D00]">AI CORE</span>
            </h1>
            <p className="text-sm text-[#A89882] mt-1">
              Default Android Home Launcher + Jetpack Compose Material 3 AI Core with Gradle 8.9 & GitHub Actions APK build.
            </p>
          </div>

          <div className="flex items-center gap-3 bg-[#0A0908] border border-[#FF6D00]/40 rounded-lg px-4 py-2.5 font-mono text-xs">
            <Terminal className="w-4 h-4 text-[#FFB300]" />
            <span className="text-[#FFB300]">./gradlew assembleDebug</span>
          </div>
        </header>

        <div className="flex flex-wrap gap-2 font-mono text-[11px]">
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300]">
            FAMPAY: ₹2,450
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FF6D00]/50 text-[#FF6D00]">
            24K GOLD: ₹7,850/g
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/50 text-[#FFB300]">
            WEATHER: 28°C CLEAR
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FF6D00]/50 text-[#FF6D00]">
            POWER: 92%
          </span>
          <span className="px-3 py-1 rounded-full bg-[#0A0908] border border-[#FFB300]/40 text-[#A89882]">
            DOCK: PHONE • MESSAGES • FAMPAY • CODM • CAMERA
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
                  activeMode === 'LISTENING' ? 'animate-[spin_1.8s_linear_infinite]' : 'animate-[spin_4s_linear_infinite]'
                }`}
              />
              <div
                className={`absolute inset-7 rounded-full border-2 border-dotted border-[#FFB300] ${
                  activeMode === 'LISTENING'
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
                CORE SPEED: {activeMode === 'LISTENING' ? '2.2x ACTIVE' : '1.0x IDLE'}
              </div>
              <div className="text-[11px] text-[#A89882] mt-1">
                Tap core to preview voice activation, golden ripple & swipe-up launcher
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

        <footer className="bg-[#0A0908] border border-[#FFB300]/25 rounded-xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs font-mono text-[#A89882]">
          <span>CI Workflow: .github/workflows/build.yml (JDK 17 Temurin → app-debug.apk)</span>
          <span className="text-[#FFB300]">Package: com.ultron.ai</span>
        </footer>
      </div>
    </div>
  );
}
