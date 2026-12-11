"use client";

import { useState } from "react";
import { Download, Upload } from "lucide-react";
import { ApiError, api, write } from "./api";
import type { Runner } from "./directory";
import { Field, Form, Panel } from "./ui";

type Mode = "INSERT_ONLY" | "UPDATE_ONLY" | "UPSERT";
type Counts = {total:number;inserted:number;updated:number;unchanged:number;skipped:number;errors:number;duplicates:number};
type Row = {line:number;sheet:string;values:Record<string,string>;uncertainNumber:boolean;wrongColumnCount:boolean};
type Plan = {
  source:Row;studentNumber:string|null;action:"INSERT"|"UPDATE"|"UNCHANGED"|"ERROR";
  issues:{column:string;reason:string;fix:string}[];
  changes:{column:string;before:string|null;after:string|null}[];
};
type Preview = {classId:number;mode:Mode;rows:Plan[];counts:Counts;revision:string};
type Result = {applied:boolean;counts:Counts;preview:Preview|null;message?:string};

const actions:Record<Plan["action"],string>={INSERT:"新規登録",UPDATE:"更新",UNCHANGED:"変更なし",ERROR:"エラー"};

function Totals({counts,preview}: {counts:Counts;preview:boolean}) {
  const items=[
    ["読み込み総件数",counts.total],
    [preview?"新規登録予定":"新規登録",counts.inserted],
    [preview?"更新予定":"更新",counts.updated],
    ["変更なし",counts.unchanged],
    [preview?"重複":"スキップ",preview?counts.duplicates:counts.skipped],
    ["エラー",counts.errors],
  ] as const;
  return <dl className="roster-counts">{items.map(([label,value])=><div key={label}><dt>{label}</dt><dd>{value}件</dd></div>)}</dl>;
}

export function RosterImport({classId,run,pending}: {classId:number;run:Runner;pending:boolean}) {
  const [mode,setMode]=useState<Mode>("UPSERT");
  const [preview,setPreview]=useState<Preview|null>(null);
  const [result,setResult]=useState<Result|null>(null);
  const [text,setText]=useState("");

  function resetPreview() {
    setPreview(null);
    setResult(null);
  }

  function readFile(format:"excel"|"csv",values:FormData) {
    return run(async()=>{
      resetPreview();
      values.set("classId",String(classId));
      values.set("mode",mode);
      setPreview(await api<Preview>(`/students/import/${format}-preview`,{method:"POST",body:values}));
    },"名簿のプレビューを表示しました。");
  }

  return <Panel title="一括取り込み" detail="学籍番号は必須です。新規登録では氏名も入力します。更新時の空欄は保存済みの値を保持します。">
    <div className="stack">
      <Field label="インポートモード"><select value={mode} disabled={pending} onChange={event=>{
        setMode(event.target.value as Mode);
        resetPreview();
      }}>
        <option value="UPSERT">新規登録・既存更新（UPSERT）</option>
        <option value="INSERT_ONLY">新規登録のみ</option>
        <option value="UPDATE_ONLY">既存学生の更新のみ</option>
      </select></Field>
      <div className="actions">
        <a className="button secondary" href="/templates/das-students-template.xlsx" download><Download size={15}/>Excelテンプレートをダウンロード</a>
        <a className="button secondary" href="/templates/das-students-template.csv" download><Download size={15}/>CSVテンプレートをダウンロード</a>
      </div>
      <Form submit={values=>readFile("excel",values)}>
        <Field label="学生名簿のExcelファイル"><input name="file" type="file" accept=".xlsx" required disabled={pending} onChange={resetPreview}/></Field>
        <div className="actions"><button className="button secondary" disabled={pending}><Upload size={15}/>Excelを読み込む</button></div>
      </Form>
      <Form submit={values=>readFile("csv",values)}>
        <Field label="学生名簿のCSVファイル"><input name="file" type="file" accept=".csv" required disabled={pending} onChange={resetPreview}/></Field>
        <div className="actions"><button className="button secondary" disabled={pending}><Upload size={15}/>CSVを読み込む</button></div>
      </Form>
      <details>
        <summary>タブ区切りで貼り付け</summary>
        <p className="note">学籍番号、氏名、GitHubユーザー名の順に貼り付けます。</p>
        <textarea aria-label="学生取り込みデータ" value={text} disabled={pending} onChange={event=>{
          setText(event.target.value);
          resetPreview();
        }}/>
        <button className="button secondary" disabled={pending||!text.trim()} onClick={()=>void run(async()=>{
          resetPreview();
          setPreview(await write<Preview>("/students/import/preview",{classId,mode,text}));
        },"名簿のプレビューを表示しました。")}>取り込み確認</button>
      </details>

      {result && <section className="stack" aria-label="インポート実行結果">
        {result.applied ? <strong>インポート実行結果</strong> :
          <p className="alert" role="alert">{result.message??"名簿の状態が変わりました。更新したプレビューを確認してください。"}</p>}
        <Totals counts={result.counts} preview={false}/>
      </section>}

      {preview && <section className="stack" aria-label="インポート前プレビュー">
        <strong>{preview.counts.total}件の登録プレビュー</strong>
        <Totals counts={preview.counts} preview={true}/>
        {preview.counts.errors>0 && <p className="alert" role="alert">エラーの行を修正し、ファイルを読み込み直してください。</p>}
        <div className="table-wrap import-review"><table>
          <thead><tr><th scope="col">行</th><th scope="col">学籍番号</th><th scope="col">処理</th>
            <th scope="col">列</th><th scope="col">更新前</th><th scope="col">更新後</th><th scope="col">原因・修正方法</th></tr></thead>
          <tbody>{preview.rows.map((row,index)=>{
            const location=[row.source.sheet,`${row.source.line}行目`].filter(Boolean).join(" ");
            const items=row.issues.length ? row.issues.map(issue=>({column:issue.column,before:null,after:null,error:issue})) :
              row.changes.map(change=>({...change,error:null}));
            return (items.length ? items : [{column:"—",before:null,after:null,error:null}]).map((item,pos)=><tr key={index+":"+pos}>
              <td>{location}</td><td>{row.studentNumber??"—"}</td><td>{actions[row.action]}</td><td>{item.column}</td>
              <td>{item.before??"—"}</td><td>{item.after??"—"}</td><td>{item.error && <><strong>{item.error.reason}</strong><p>{item.error.fix}</p></>}</td>
            </tr>);
          })}</tbody>
        </table></div>
        <div className="actions"><button className="button primary" disabled={pending || preview.counts.errors>0}
          onClick={()=>void run(async()=>{
            try {
              const response=await write<Result>("/students/import",{
                classId,mode:preview.mode,rows:preview.rows.map(row=>row.source),revision:preview.revision,
              });
              setResult(response);
              setPreview(response.preview);
            } catch (error) {
              if (!(error instanceof ApiError) || error.status!==409 || !error.details?.counts) throw error;
              setResult({applied:false,counts:error.details.counts as Counts,preview:null,message:error.message});
              setPreview(null);
            }
          },"")}>一括登録・更新</button></div>
      </section>}
    </div>
  </Panel>;
}
