package io.nekohasekai.sagernet.fmt.tsubasa;

import com.esotericsoftware.kryo.io.ByteBufferInput;
import com.esotericsoftware.kryo.io.ByteBufferOutput;

import io.nekohasekai.sagernet.fmt.AbstractBean;

// tsubasa 节点（AFK-in-RL/tsubasa 分享链接 tsubasa:// 的字段）：
// 密码在 userinfo，transport/obfs/sni/look/hello/via/ip/also/ports 在 query。
// 运行走内置 yamabiko 核心 sidecar（PolyForm Noncommercial，非商用）。
public class TsubasaBean extends AbstractBean {

    public String password;
    public String transport; // udp（默认）| faketcp | faketcp-auto
    public String obfs;      // "" | none | tls
    public String sni;
    public String look;      // "" | quic | tls
    public String hello;
    public String via;
    public String ip;
    public String also;
    public String ports;

    @Override
    public void initializeDefaultValues() {
        super.initializeDefaultValues();
        if (password == null) password = "";
        if (transport == null || transport.isEmpty()) transport = "udp";
        if (obfs == null) obfs = "";
        if (sni == null) sni = "";
        if (look == null) look = "";
        if (hello == null) hello = "";
        if (via == null) via = "";
        if (ip == null) ip = "";
        if (also == null) also = "";
        if (ports == null) ports = "";
    }

    @Override
    public void serialize(ByteBufferOutput output) {
        output.writeInt(1);
        super.serialize(output);
        output.writeString(password);
        output.writeString(transport);
        output.writeString(obfs);
        output.writeString(sni);
        output.writeString(look);
        output.writeString(hello);
        output.writeString(via);
        output.writeString(ip);
        output.writeString(also);
        output.writeString(ports);
    }

    @Override
    public void deserialize(ByteBufferInput input) {
        int version = input.readInt();
        super.deserialize(input);
        password = input.readString();
        transport = input.readString();
        obfs = input.readString();
        sni = input.readString();
        look = input.readString();
        hello = input.readString();
        via = input.readString();
        ip = input.readString();
        also = input.readString();
        ports = input.readString();
    }

}
