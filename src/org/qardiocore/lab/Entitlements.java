package org.qardiocore.lab;
/** Store integration boundary. Internal diagnostic exports remain available; no fake purchases. */
public interface Entitlements {
 boolean pro();boolean supporter();boolean internalBuild();
 final class Diagnostic implements Entitlements {public boolean pro(){return false;}public boolean supporter(){return false;}public boolean internalBuild(){return true;}}
}
