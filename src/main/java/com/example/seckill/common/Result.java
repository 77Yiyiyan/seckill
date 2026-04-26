package com.example.seckill.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result<T> {

    private int code;      // 200成功 500失败
    private String msg;    // 提示信息
    private T data;        // 具体数据

    // 成功（不带数据）
    public static <T> Result<T> success(String msg) {
        return new Result<>(200, msg, null);
    }

    // 成功（带数据）
    public static <T> Result<T> success(String msg, T data) {
        return new Result<>(200, msg, data);
    }

    // 失败
    public static <T> Result<T> fail(String msg) {
        return new Result<>(500, msg, null);
    }
}