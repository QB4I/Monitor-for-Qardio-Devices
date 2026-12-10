import org.qardiocore.lab.*;
public class ContactLegalTest {
 public static void main(String[] args) {
  if(!"kubachilab@gmail.com".equals(ProjectLinks.PUBLIC_CONTACT)||!"QB4ILab".equals(ProjectLinks.PUBLISHER))throw new AssertionError("Wrong public contact");
  if(LegalAcceptance.current("1.0","1.0",123))throw new AssertionError("Old acceptance must not authorize new policy");
  if(LegalAcceptance.current(LegalAcceptance.TERMS_VERSION,LegalAcceptance.PRIVACY_VERSION,0))throw new AssertionError("No acceptance timestamp");
  if(LegalAcceptance.current("",LegalAcceptance.PRIVACY_VERSION,123))throw new AssertionError("Partial acceptance");
  if(!LegalAcceptance.current(LegalAcceptance.TERMS_VERSION,LegalAcceptance.PRIVACY_VERSION,123))throw new AssertionError("Current accepted versions");
  System.out.println("CONTACT_LEGAL_PASS checks=5");
 }
}
