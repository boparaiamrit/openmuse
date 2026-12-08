import { h } from 'preact';
import { html } from './core.js';
// Lucide icons (ISC licence, lucide.dev). Every icon referenced by the UI,
// tools, and all 108 workflow templates is explicitly registered here.
import {
  Activity, AlarmClock, ArrowRight, ArrowUp, ArrowUpRight, AtSign, AudioLines, Ban, BatteryLow, BatteryMedium, BedDouble, BedSingle, Bell, BellOff, BellRing,
  Bluetooth, BookOpen, Brain, Briefcase, Cake, Calculator, CalendarDays, CalendarPlus, CalendarRange, CalendarSearch, Camera, Car,
  CarTaxiFront, Check, ChevronDown, ChevronLeft, ChevronRight, ChevronUp, CircleDot, CircleHelp, CircleSlash, ClipboardCheck,
  ClipboardCopy, Clock, CloudSun, Coffee, Coins, Compass, CookingPot, Copy, Download, Droplet, Dumbbell, ExternalLink, Eye, EyeOff, FileText,
  FolderDown, FolderOpen, FolderTree, Footprints, FormInput, Gauge, Globe, GraduationCap, Hand, HardDrive, Headphones, Heart, HeartPulse, History, Hourglass, House,
  Image, ImagePlus, Images, Inbox, Info, Keyboard, KeyRound, Languages, LayoutGrid, LayoutList, Lightbulb, List, ListPlus, ListTodo,
  Lock, Luggage, Mail, MapPin, Maximize2, Megaphone, MessageCircle, MessageSquare, MessageSquareText, MessagesSquare, Mic, MicOff,
  Minus, MonitorPlay, Moon, MoonStar, MousePointerClick, MoveVertical, Music, Navigation, Newspaper, NotebookPen, NotebookText, Package,
  Pause, PenLine, PenTool, Pencil, PhoneMissed, Plane, Play, Plus, Podcast, RadioTower, Receipt, RefreshCw, Repeat, Reply, RotateCcw,
  Scale, ScanEye, ScrollText, Search, Send, SendHorizontal, Settings, Settings2, Share2, Shield, ShieldCheck, ShoppingBag, ShoppingCart,
  Signal, Siren, SkipForward, SlidersHorizontal, Smartphone, Sparkles, Square, SquarePen, Sun, SunMoon, Sunrise, Sunset, Tag, Target, ThumbsUp, Timer,
  TrainFront, Trash2, TrendingUp, TriangleAlert, Truck, Undo2, Users, Volume2, VolumeX, Wallet, Wifi, Wind, X, Zap,
} from 'lucide';

// short names used across the UI → Lucide icons
const BASE = {
  chat: MessageSquare, phone: Smartphone, left: ChevronLeft, right: ChevronRight, down: ChevronDown, up: ChevronUp,
  arrowRight: ArrowRight, arrowUpRight: ArrowUpRight, sliders: SlidersHorizontal,
  spark: Sparkles, hand: Hand, bubble: MessageCircle, minimize: ChevronDown, expand: Maximize2, gear: Settings,
  plus: Plus, x: X, send: SendHorizontal, arrowUp: ArrowUp, stop: Square, check: Check, alert: TriangleAlert,
  refresh: RefreshCw, history: History, edit: Pencil, newChat: SquarePen, trash: Trash2, copy: Copy, ext: ExternalLink,
  search: Search, list: List, play: Play, keyboard: Keyboard, shield: ShieldCheck, image: Image, mic: Mic, micOff: MicOff,
  wave: AudioLines, volume: Volume2, mute: VolumeX, clock: Clock, key: KeyRound, gauge: Gauge, coins: Coins, info: Info,
  lock: Lock, log: ScrollText, eye: Eye, eyeOff: EyeOff, minus: Minus, bell: BellRing, battery: BatteryMedium, ban: Ban, help: CircleHelp, zap: Zap,
  library: LayoutGrid, tap: MousePointerClick, scroll: MoveVertical, home: House, back: Undo2, globe: Globe, brain: Brain,
};

// any icon by its Lucide name (templates, categories)
const BY_NAME = {
  Activity, AlarmClock, ArrowRight, ArrowUpRight, AtSign, BatteryLow, BatteryMedium, BedDouble, BedSingle, Bell, BellOff, Bluetooth, BookOpen, Brain, Briefcase,
  Cake, Calculator, CalendarDays, CalendarPlus, CalendarRange, CalendarSearch, Camera, Car, CarTaxiFront, CircleDot, CircleHelp,
  CircleSlash, ClipboardCheck, ClipboardCopy, Clock, CloudSun, Coffee, Compass, CookingPot, Download, Droplet, Dumbbell, FileText,
  FolderDown, FolderOpen, FolderTree, Footprints, FormInput, Globe, GraduationCap, HardDrive, Headphones, Heart, HeartPulse, History, Hourglass, ImagePlus, Images, Inbox,
  Languages, LayoutGrid, LayoutList, Lightbulb, ListPlus, ListTodo, Luggage, Mail, MapPin, Megaphone, MessageCircle,
  MessageSquareText, MessagesSquare, MonitorPlay, Moon, MoonStar, Music, Navigation, Newspaper, NotebookPen, NotebookText, Package,
  Pause, PenLine, PenTool, PhoneMissed, Plane, Play, Podcast, RadioTower, Receipt, Repeat, Reply, RotateCcw, Scale, ScanEye, Search, Send,
  Settings2, Share2, Shield, ShoppingBag, ShoppingCart, Signal, Siren, SkipForward, SlidersHorizontal, Smartphone, Sparkles, Sun, SunMoon, Sunrise,
  Sunset, Tag, Target, ThumbsUp, Timer, TrainFront, TrendingUp, Truck, Undo2, Users, Volume2, Wallet, Wifi, Wind, Zap,
};

export function Icon({ name, size = 18, class: cls = '', stroke = 1.85 }) {
  const node = BASE[name] || BY_NAME[name] || BY_NAME.Sparkles;
  return html`<svg class=${'ico ' + cls} width=${size} height=${size} viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width=${stroke} stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    ${node.map(([tag, attrs]) => h(tag, attrs))}
  </svg>`;
}

export const hasIcon = (name) => !!(BASE[name] || BY_NAME[name]);
