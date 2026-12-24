package com.dot.ujingshower.ui;

import com.dot.ujingshower.backend.NativeLogin;

/** Pure presentation mapping, independent of Android, network and credentials. */
public final class LoginPresentation {
    public enum Screen { BLOCKED, PHONE, CHALLENGE, CODE, SENDING, CHECKING, SIGNED_IN, UNKNOWN_RESULT, RETRY_LATER }
    public final Screen screen;
    public final String reason;
    private LoginPresentation(Screen s,String text){screen=s;reason=text;}
    public static LoginPresentation of(NativeLogin.Stage loginStage,boolean loginBusy,boolean verifying,boolean resultUnknown){
        Screen screen;
        String reason;
        if(loginBusy){
            screen=verifying?Screen.CHECKING:Screen.SENDING;
            reason="请求正在处理。请勿重复提交。";
        }else if(resultUnknown){
            screen=Screen.UNKNOWN_RESULT;
            reason="没有收到明确结果，没有自动重发验证码或登录请求。";
        }else switch(loginStage){
            case UNCONFIGURED:
                screen=Screen.BLOCKED;
                reason="登录配置不可用，不能发送验证码或登录。";break;
            case IDLE:
                screen=Screen.PHONE;
                reason="只使用你本人的 U净 手机号。点获取后才会发起请求，验证码只用于本次登录。";break;
            case CHALLENGE_REQUIRED:
                screen=Screen.CHALLENGE;
                reason="服务要求额外安全验证，当前无法继续。请稍后再试。";break;
            case SMS_SENT:
                screen=Screen.CODE;
                reason="服务已受理验证码请求。请输入本人收到的短信验证码。";break;
            case AUTHENTICATED:
                screen=Screen.SIGNED_IN;
                reason="身份验证成功。浴室与用水码仍需单独获取，此状态不表示已激活。";break;
            case EXPIRED:
                screen=Screen.RETRY_LATER;
                reason="本次验证已过期。结束此次登录后，可重新发起请求。";break;
            default:
                screen=Screen.UNKNOWN_RESULT;
                reason="服务未返回可确认的结果，不会自动重发。";break;
        }
        return new LoginPresentation(screen,reason);
    }
}
