// @vitest-environment jsdom
import { cleanup,render,screen,within } from "@testing-library/react";
import { afterEach,expect,it } from "vitest";
import { ReportLinks,ResultTable } from "../app/ui";

afterEach(cleanup);

it("確定済み評価の出力形式に対応するリンクを表示する",()=>{
  render(<ReportLinks href={format=>"/report?format="+format}/>);
  expect(screen.getByRole("link",{name:"PDF"}).getAttribute("href")).toBe("/report?format=pdf");
  expect(screen.getByRole("link",{name:"Excel"}).getAttribute("href")).toBe("/report?format=xlsx");
  expect(screen.getAllByRole("link")).toHaveLength(7);
});

it("未評価を0点表示に置き換えず学生と役職を表示する",()=>{
  render(<ResultTable people={[{studentId:1,name:"検証 学生",number:"S01",roles:["PL"],teamPoints:null,rolePoints:null,
    individualPoints:0,total:null,rank:null}]}/>);
  const row=screen.getByRole("row",{name:/検証 学生/});
  expect(within(row).getByText("PL")).toBeTruthy();
  expect(within(row).getByText("0",{exact:true})).toBeTruthy();
  expect(within(row).getAllByText("—",{exact:true})).toHaveLength(4);
});
