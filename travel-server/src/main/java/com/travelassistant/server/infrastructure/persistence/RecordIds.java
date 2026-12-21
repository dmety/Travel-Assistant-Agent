package com.travelassistant.server.infrastructure.persistence;

/** 为业务记录分配编号。接口继续使用字符串，以兼容已有编号。 */
public interface RecordIds {
  String next();
}
