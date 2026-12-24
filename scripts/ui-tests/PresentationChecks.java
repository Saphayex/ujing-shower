import com.dot.ujingshower.backend.NativeLogin;
import com.dot.ujingshower.ui.LoginPresentation;
public final class PresentationChecks {
  static int count=0;
  static void check(NativeLogin.Stage input, boolean busy, boolean verify, boolean uncertain, LoginPresentation.Screen output) {
    if(LoginPresentation.of(input,busy,verify,uncertain).screen!=output) throw new AssertionError(output);
    System.out.println("PASS "+input+" -> "+output);count++;
  }
  public static void main(String[] args) {
    NativeLogin live=NativeLogin.production();
    check(live.state(),false,false,false,LoginPresentation.Screen.PHONE);
    check(NativeLogin.Stage.IDLE,false,false,false,LoginPresentation.Screen.PHONE);
    check(NativeLogin.Stage.CHALLENGE_REQUIRED,false,false,false,LoginPresentation.Screen.CHALLENGE);
    check(NativeLogin.Stage.SMS_SENT,false,false,false,LoginPresentation.Screen.CODE);
    check(NativeLogin.Stage.AUTHENTICATED,false,false,false,LoginPresentation.Screen.SIGNED_IN);
    check(NativeLogin.Stage.EXPIRED,false,false,false,LoginPresentation.Screen.RETRY_LATER);
    check(NativeLogin.Stage.UNKNOWN,false,false,false,LoginPresentation.Screen.UNKNOWN_RESULT);
    check(NativeLogin.Stage.IDLE,true,false,false,LoginPresentation.Screen.SENDING);
    check(NativeLogin.Stage.SMS_SENT,true,true,false,LoginPresentation.Screen.CHECKING);
    check(NativeLogin.Stage.IDLE,false,false,true,LoginPresentation.Screen.UNKNOWN_RESULT);
    System.out.println(count+" UI state mappings checked. Host JVM; no Android click or network.");
  }
}
