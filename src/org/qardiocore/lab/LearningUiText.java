package org.qardiocore.lab;
/** Plain local-learning explanations. Observational confidence is never medical validation. */
public final class LearningUiText {
 public static final String ABOUT_TITLE="Automatic calibration & personal baseline";
 public static final String DISPLAY="The app automatically adapts the ECG display to your signal. During the first clean part of a recording it estimates baseline, amplitude and noise so the waveform remains readable. Raw ECG recordings are preserved separately and are never changed by display processing.";
 public static final String PERSONAL="With continued use, good-quality sections build a local personal baseline for estimated heart rate, RR/HRV and relative signal characteristics. Comparable rest and activity contexts are kept separate. Poor-contact, high-motion, incomplete and uncertain sections are excluded where possible.";
 public static final String PHYSICAL="Automatic display calibration and personal baselines are not medical calibration or diagnosis. Physical ECG amplitude has not been independently verified; raw counts are not claimed as exact millivolts. More time wearing Core cannot establish an unknown hardware voltage gain.";
 public static final String PRIVACY="Personal baselines are calculated locally from your recordings. This build has no automatic cloud upload or mandatory account. Sharing is your choice. Learning summaries do not duplicate raw ECG.";
 public static final String SAFETY="For recording and review only. Not for diagnosis or emergency monitoring. A difference from your usual range is not a medical interpretation. Consider sharing the recording with a healthcare professional if you have concerns or symptoms.";
 public static final String LEARNING="Personal baseline is being built automatically as you use the app. New clean, comparable sections improve it; confidence describes the amount and quality of observational evidence, not clinical accuracy.";
 private LearningUiText(){}
}
