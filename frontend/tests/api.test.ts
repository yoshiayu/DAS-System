import { describe, expect, it } from "vitest";
import { num, query } from "../app/api";

describe("API表示", () => {
  it("未評価と未実施の得点を表示し分ける", () => {
    expect(num(null)).toBe("—");
    expect(num(0)).toBe("0");
    expect(num(82.6)).toBe("82.6");
  });
  it("任意のフィルターを省略し値をエンコードする", () => {
    expect(query("/students",{ classId:3,member:undefined,role:"主任" })).toBe("/students?classId=3&role=%E4%B8%BB%E4%BB%BB");
  });
});
