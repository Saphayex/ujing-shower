import com.dot.ujingshower.ui.ShowerViewPolicy;
/** No Android framework, network, service calls, or real customer data. */
public final class ShowerViewSafetyChecks {
    static int n;
    static void ok(boolean v){if(!v)throw new AssertionError("case "+(n+1));n++;}
    public static void main(String[] args){
        String sample="08654321";
        ok(ShowerViewPolicy.code(sample,false).equals(ShowerViewPolicy.MASK));
        ok(!ShowerViewPolicy.code(sample,false).contains("0"));
        ok(ShowerViewPolicy.code(sample,true).equals("0865 4321"));
        ok(!ShowerViewPolicy.hasCode("１２３４５６７８"));
        ok(ShowerViewPolicy.code(null,true).equals("—"));
        ok(ShowerViewPolicy.code("1234567",false).equals("—"));
        ok(ShowerViewPolicy.balance(0).equals("¥0.00"));
        ok(ShowerViewPolicy.balance(380).equals("¥3.80"));
        ok(ShowerViewPolicy.balance(-1).equals("未知"));
        String known=ShowerViewPolicy.confirmation("测试浴室",2,1,false);
        ok(known.contains("测试浴室")&&known.contains("2 小时"));
        ok(known.contains("¥0.01")&&!known.contains("不足"));
        ok(known.contains("费用")&&known.contains("不充值")&&known.contains("不购票"));
        String warn=ShowerViewPolicy.confirmation("测试浴室",1,-1,true);
        ok(warn.contains("服务端提示")&&warn.contains("小票不足"));
        ok(warn.contains("余额未知")&&!warn.contains("¥0"));
        ShowerViewPolicy.ExpiryGate g=new ShowerViewPolicy.ExpiryGate();
        ok(!g.take(0,1000));ok(!g.take(1000,999));ok(g.take(1000,1000));
        ok(!g.take(1000,1001));ok(!g.take(1000,1002));ok(!g.take(1000,999));
        ok(!g.take(3000,2999));ok(g.take(3000,3000));ok(!g.take(3000,3001));
        g.reset();ok(g.take(3000,3002));
        System.out.println("PASS "+n+" shower UI policy assertions (offline).");
    }
}
