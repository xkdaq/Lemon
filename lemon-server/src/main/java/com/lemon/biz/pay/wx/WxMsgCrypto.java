package com.lemon.biz.pay.wx;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 小程序「消息推送」的验签和加解密（微信标准消息加解密方案）。
 * <ul>
 *   <li>URL 验证 / 明文模式：signature = sha1(把 token、timestamp、nonce 按字典序排序后拼接)</li>
 *   <li>安全模式：msg_signature = sha1(token、timestamp、nonce、Encrypt 排序拼接)；
 *       Encrypt 为 AES-256-CBC（key = Base64(EncodingAESKey + "=")，IV = key 前 16 字节，PKCS#7 按 32 字节补位），
 *       明文 = 16 字节随机串 + 4 字节网络序长度 + 消息 + AppID</li>
 * </ul>
 */
public final class WxMsgCrypto {

    private WxMsgCrypto() {
    }

    public static String sha1Sign(String... parts) {
        String[] arr = Arrays.copyOf(parts, parts.length);
        Arrays.sort(arr);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            return HexFormat.of().formatHex(md.digest(String.join("", arr).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verify(String expected, String... parts) {
        return expected != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                sha1Sign(parts).getBytes(StandardCharsets.UTF_8));
    }

    /** 解密安全模式的 Encrypt 字段，校验末尾的 AppID（appid 为空时不校验），返回消息明文 */
    public static String decrypt(String aesKey, String encrypted, String appid) {
        byte[] key = Base64.getDecoder().decode(aesKey + "=");
        byte[] plain;
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(key, 0, 16));
            plain = cipher.doFinal(Base64.getDecoder().decode(encrypted));
        } catch (Exception e) {
            throw new IllegalArgumentException("消息解密失败", e);
        }
        int pad = plain[plain.length - 1] & 0xff;
        if (pad < 1 || pad > 32) {
            pad = 0;
        }
        byte[] content = Arrays.copyOfRange(plain, 0, plain.length - pad);
        int len = ByteBuffer.wrap(content, 16, 4).getInt();
        if (len < 0 || 20 + len > content.length) {
            throw new IllegalArgumentException("消息长度不正确");
        }
        String msg = new String(content, 20, len, StandardCharsets.UTF_8);
        String fromAppid = new String(content, 20 + len, content.length - 20 - len, StandardCharsets.UTF_8);
        if (appid != null && !appid.isEmpty() && !appid.equals(fromAppid)) {
            throw new IllegalArgumentException("消息的 AppID 不匹配");
        }
        return msg;
    }

    /** 加密（只用于测试构造推送） */
    public static String encrypt(String aesKey, String random16, String msg, String appid) {
        byte[] key = Base64.getDecoder().decode(aesKey + "=");
        byte[] msgBytes = msg.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(random16.getBytes(StandardCharsets.UTF_8));
        out.writeBytes(ByteBuffer.allocate(4).putInt(msgBytes.length).array());
        out.writeBytes(msgBytes);
        out.writeBytes(appid.getBytes(StandardCharsets.UTF_8));
        int pad = 32 - out.size() % 32;
        for (int i = 0; i < pad; i++) {
            out.write(pad);
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(key, 0, 16));
            return Base64.getEncoder().encodeToString(cipher.doFinal(out.toByteArray()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
