package org.qardiocore.lab;
public final class LegalAcceptance {
 public static final String TERMS_VERSION="1.1", PRIVACY_VERSION="1.1";
 public static final String PREFS="legal_acceptance", TERMS_KEY="terms_version", PRIVACY_KEY="privacy_version", ACCEPTED_AT="accepted_at";
 private LegalAcceptance(){}
 public static boolean current(String terms,String privacy,long acceptedAt){return TERMS_VERSION.equals(terms)&&PRIVACY_VERSION.equals(privacy)&&acceptedAt>0;}
}
