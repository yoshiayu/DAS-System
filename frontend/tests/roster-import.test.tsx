// @vitest-environment jsdom
import { cleanup,fireEvent,render,screen,waitFor,within } from "@testing-library/react";
import { afterEach,expect,it,vi } from "vitest";
import { RosterImport } from "../app/roster-import";
import { ApiError,api,write } from "../app/api";

vi.mock("../app/api",async original=>({...await original<typeof import("../app/api")>(),api:vi.fn(),write:vi.fn()}));
afterEach(()=>{cleanup();vi.resetAllMocks();});

it("defaults to UPSERT and shows all row errors before allowing any commit",async()=>{
  vi.mocked(api).mockResolvedValue({
    classId:1,mode:"UPSERT",revision:"test",
    counts:{total:2,inserted:0,updated:0,unchanged:0,skipped:0,errors:2,duplicates:1},
    rows:[{source:{line:2,sheet:"学生"},studentNumber:"001",action:"ERROR",changes:[],
      issues:[{column:"GitHubユーザー名",reason:"形式不正",fix:"@を除いてください。"}]},
    {source:{line:4,sheet:"学生"},studentNumber:"004",action:"ERROR",changes:[],
      issues:[{column:"GitHubユーザー名",reason:"学籍番号 001 に登録済みです。",fix:"本人の値を確認してください。"}]}],
  });
  render(<RosterImport classId={1} run={async action=>{await action();}} pending={false}/>);
  const mode=screen.getByRole("combobox",{name:"インポートモード"}) as HTMLSelectElement;
  expect(mode.value).toBe("UPSERT");
  const input=screen.getByLabelText("学生名簿のExcelファイル");
  fireEvent.change(input,{target:{files:[new File(["xlsx"],"roster.xlsx")]}});
  fireEvent.submit(input.closest("form")!);
  const preview=await screen.findByRole("region",{name:"インポート前プレビュー"});
  expect(within(preview).getByRole("row",{name:/学生 2行目.*001.*形式不正/})).toBeTruthy();
  expect(within(preview).getByRole("row",{name:/学生 4行目.*004.*学籍番号 001/})).toBeTruthy();
  expect((within(preview).getByRole("button",{name:"一括登録・更新"}) as HTMLButtonElement).disabled).toBe(true);
  expect(write).not.toHaveBeenCalled();
  fireEvent.change(mode,{target:{value:"UPDATE_ONLY"}});
  expect(screen.queryByRole("region",{name:"インポート前プレビュー"})).toBeNull();
});

it("displays rollback counts without leaving an executable preview",async()=>{
  const counts={total:1,inserted:1,updated:0,unchanged:0,skipped:0,errors:0,duplicates:0};
  vi.mocked(api).mockResolvedValue({classId:1,mode:"UPSERT",revision:"rollback",counts,rows:[{
    source:{line:2,sheet:"学生"},studentNumber:"001",action:"INSERT",issues:[],changes:[],
  }]});
  vi.mocked(write).mockRejectedValue(new ApiError(409,"学生 2行目で競合しました。全件を取り消しました。",{
    counts:{...counts,inserted:0,errors:1},
  }));
  render(<RosterImport classId={1} run={async action=>{await action();}} pending={false}/>);
  fireEvent.submit(screen.getByLabelText("学生名簿のExcelファイル").closest("form")!);
  fireEvent.click(await screen.findByRole("button",{name:"一括登録・更新"}));
  const result=await screen.findByRole("region",{name:"インポート実行結果"});
  expect(within(result).getByRole("alert").textContent).toContain("全件を取り消しました");
  expect(screen.queryByRole("button",{name:"一括登録・更新"})).toBeNull();
});

it("shows both values and asks for confirmation again when the preview is stale",async()=>{
  const source={line:2,sheet:"",values:{studentNumber:"001",name:"更新後"},uncertainNumber:false,wrongColumnCount:false};
  const initial={
    classId:1,mode:"UPSERT",revision:"one",
    counts:{total:1,inserted:0,updated:1,unchanged:0,skipped:0,errors:0,duplicates:0},
    rows:[{source,studentNumber:"001",action:"UPDATE",issues:[],changes:[{column:"氏名",before:"更新前",after:"更新後"}]}],
  };
  vi.mocked(api).mockResolvedValue(initial);
  vi.mocked(write).mockResolvedValueOnce({
    applied:false,counts:{...initial.counts,updated:0,skipped:1},preview:{...initial,revision:"two"},
  }).mockResolvedValueOnce({applied:true,counts:initial.counts,preview:null});
  render(<RosterImport classId={1} run={async action=>{await action();}} pending={false}/>);
  const input=screen.getByLabelText("学生名簿のCSVファイル");
  fireEvent.change(input,{target:{files:[new File(["csv"],"roster.csv")]}});
  fireEvent.submit(input.closest("form")!);
  const preview=await screen.findByRole("region",{name:"インポート前プレビュー"});
  expect(within(preview).getByRole("row",{name:/001.*氏名.*更新前.*更新後/})).toBeTruthy();
  fireEvent.click(within(preview).getByRole("button",{name:"一括登録・更新"}));
  expect((await screen.findByRole("alert")).textContent).toContain("名簿の状態が変わりました");
  fireEvent.click(screen.getByRole("button",{name:"一括登録・更新"}));
  await waitFor(()=>expect(screen.queryByRole("region",{name:"インポート前プレビュー"})).toBeNull());
  expect(write).toHaveBeenNthCalledWith(2,"/students/import",{classId:1,mode:"UPSERT",rows:[source],revision:"two"});
});
