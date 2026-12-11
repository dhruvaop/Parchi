/**
 * Stage 0 shell dictionary — 12 languages. Plain strings only (rendered as text nodes, never as HTML).
 * "Hinglish" = Hindi written in Roman script. Brand name "ParchiFlow" is never translated.
 * Native-speaker review of these strings is tracked for the Language Audit agent (Stage 5).
 */
export const LANGUAGES = [
  { code: "en", label: "English" },
  { code: "hinglish", label: "Hinglish" },
  { code: "hi", label: "हिन्दी" },
  { code: "bn", label: "বাংলা" },
  { code: "mr", label: "मराठी" },
  { code: "ta", label: "தமிழ்" },
  { code: "te", label: "తెలుగు" },
  { code: "gu", label: "ગુજરાતી" },
  { code: "kn", label: "ಕನ್ನಡ" },
  { code: "ml", label: "മലയാളം" },
  { code: "pa", label: "ਪੰਜਾਬੀ" },
  { code: "or", label: "ଓଡ଼ିଆ" },
] as const;

export type LangCode = (typeof LANGUAGES)[number]["code"];

export type Messages = {
  tagline: string;
  shellTitle: string;
  backend: string;
  checking: string;
  up: string;
  down: string;
  recheck: string;
  language: string;
  stage: string;
  creator: string;
  builtBy: string;
};

export const translations: Record<LangCode, Messages> = {
  en: {
    tagline: "Fast digital parchi for kirana shops",
    shellTitle: "System status",
    backend: "Backend",
    checking: "Checking…",
    up: "Online",
    down: "Offline",
    recheck: "Check again",
    language: "Language",
    stage: "Stage",
    creator: "Creator",
    builtBy: "Built by",
  },
  hinglish: {
    tagline: "Kirana dukaan ke liye tez digital parchi",
    shellTitle: "System ki sthiti",
    backend: "Backend",
    checking: "Check ho raha hai…",
    up: "Chalu hai",
    down: "Band hai",
    recheck: "Dobara check karein",
    language: "Bhasha",
    stage: "Stage",
    creator: "Creator",
    builtBy: "Banaya hai",
  },
  hi: {
    tagline: "किराना दुकानों के लिए तेज़ डिजिटल पर्ची",
    shellTitle: "सिस्टम की स्थिति",
    backend: "बैकएंड",
    checking: "जाँच हो रही है…",
    up: "चालू है",
    down: "बंद है",
    recheck: "फिर से जाँचें",
    language: "भाषा",
    stage: "चरण",
    creator: "निर्माता",
    builtBy: "निर्माता",
  },
  bn: {
    tagline: "মুদি দোকানের জন্য দ্রুত ডিজিটাল পর্চি",
    shellTitle: "সিস্টেমের অবস্থা",
    backend: "ব্যাকএন্ড",
    checking: "যাচাই করা হচ্ছে…",
    up: "চালু আছে",
    down: "বন্ধ আছে",
    recheck: "আবার যাচাই করুন",
    language: "ভাষা",
    stage: "ধাপ",
    creator: "নির্মাতা",
    builtBy: "তৈরি করেছেন",
  },
  mr: {
    tagline: "किराणा दुकानांसाठी जलद डिजिटल पर्ची",
    shellTitle: "प्रणालीची स्थिती",
    backend: "बॅकएंड",
    checking: "तपासत आहे…",
    up: "सुरू आहे",
    down: "बंद आहे",
    recheck: "पुन्हा तपासा",
    language: "भाषा",
    stage: "टप्पा",
    creator: "निर्माता",
    builtBy: "निर्मिती",
  },
  ta: {
    tagline: "மளிகைக் கடைகளுக்கான விரைவான டிஜிட்டல் பர்ச்சி",
    shellTitle: "அமைப்பின் நிலை",
    backend: "பின்தளம்",
    checking: "சரிபார்க்கிறது…",
    up: "இயங்குகிறது",
    down: "நிறுத்தப்பட்டுள்ளது",
    recheck: "மீண்டும் சரிபார்",
    language: "மொழி",
    stage: "நிலை",
    creator: "உருவாக்குநர்",
    builtBy: "உருவாக்கியவர்",
  },
  te: {
    tagline: "కిరాణా దుకాణాల కోసం వేగవంతమైన డిజిటల్ పర్చీ",
    shellTitle: "సిస్టమ్ స్థితి",
    backend: "బ్యాకెండ్",
    checking: "తనిఖీ చేస్తోంది…",
    up: "పని చేస్తోంది",
    down: "ఆగిపోయింది",
    recheck: "మళ్లీ తనిఖీ చేయండి",
    language: "భాష",
    stage: "దశ",
    creator: "సృష్టికర్త",
    builtBy: "తయారు చేసినవారు",
  },
  gu: {
    tagline: "કરિયાણાની દુકાનો માટે ઝડપી ડિજિટલ પર્ચી",
    shellTitle: "સિસ્ટમની સ્થિતિ",
    backend: "બેકએન્ડ",
    checking: "તપાસી રહ્યું છે…",
    up: "ચાલુ છે",
    down: "બંધ છે",
    recheck: "ફરી તપાસો",
    language: "ભાષા",
    stage: "તબક્કો",
    creator: "સર્જક",
    builtBy: "બનાવનાર",
  },
  kn: {
    tagline: "ಕಿರಾಣಿ ಅಂಗಡಿಗಳಿಗಾಗಿ ವೇಗದ ಡಿಜಿಟಲ್ ಪರ್ಚಿ",
    shellTitle: "ಸಿಸ್ಟಮ್ ಸ್ಥಿತಿ",
    backend: "ಬ್ಯಾಕೆಂಡ್",
    checking: "ಪರಿಶೀಲಿಸಲಾಗುತ್ತಿದೆ…",
    up: "ಚಾಲನೆಯಲ್ಲಿದೆ",
    down: "ಸ್ಥಗಿತಗೊಂಡಿದೆ",
    recheck: "ಮತ್ತೆ ಪರಿಶೀಲಿಸಿ",
    language: "ಭಾಷೆ",
    stage: "ಹಂತ",
    creator: "ರಚನೆಕಾರ",
    builtBy: "ನಿರ್ಮಿಸಿದವರು",
  },
  ml: {
    tagline: "പലചരക്ക് കടകൾക്കായുള്ള വേഗത്തിലുള്ള ഡിജിറ്റൽ പർച്ചി",
    shellTitle: "സിസ്റ്റം നില",
    backend: "ബാക്ക്എൻഡ്",
    checking: "പരിശോധിക്കുന്നു…",
    up: "പ്രവർത്തിക്കുന്നു",
    down: "പ്രവർത്തിക്കുന്നില്ല",
    recheck: "വീണ്ടും പരിശോധിക്കുക",
    language: "ഭാഷ",
    stage: "ഘട്ടം",
    creator: "സ്രഷ്ടാവ്",
    builtBy: "നിർമ്മാതാവ്",
  },
  pa: {
    tagline: "ਕਰਿਆਨਾ ਦੁਕਾਨਾਂ ਲਈ ਤੇਜ਼ ਡਿਜੀਟਲ ਪਰਚੀ",
    shellTitle: "ਸਿਸਟਮ ਦੀ ਸਥਿਤੀ",
    backend: "ਬੈਕਐਂਡ",
    checking: "ਜਾਂਚ ਹੋ ਰਹੀ ਹੈ…",
    up: "ਚਾਲੂ ਹੈ",
    down: "ਬੰਦ ਹੈ",
    recheck: "ਦੁਬਾਰਾ ਜਾਂਚੋ",
    language: "ਭਾਸ਼ਾ",
    stage: "ਪੜਾਅ",
    creator: "ਨਿਰਮਾਤਾ",
    builtBy: "ਬਣਾਉਣ ਵਾਲੇ",
  },
  or: {
    tagline: "କିରାଣା ଦୋକାନ ପାଇଁ ଦ୍ରୁତ ଡିଜିଟାଲ ପର୍ଚ୍ଚି",
    shellTitle: "ସିଷ୍ଟମ ସ୍ଥିତି",
    backend: "ବ୍ୟାକଏଣ୍ଡ",
    checking: "ଯାଞ୍ଚ ହେଉଛି…",
    up: "ଚାଲୁ ଅଛି",
    down: "ବନ୍ଦ ଅଛି",
    recheck: "ପୁଣି ଯାଞ୍ଚ କରନ୍ତୁ",
    language: "ଭାଷା",
    stage: "ପର୍ଯ୍ୟାୟ",
    creator: "ସ୍ରଷ୍ଟା",
    builtBy: "ନିର୍ମାତା",
  },
};
