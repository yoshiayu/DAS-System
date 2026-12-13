"use client";
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { AlertCircle, ArrowUpRight, Download, FileText, Inbox, Maximize2 } from "lucide-react";
import type { ECharts, EChartsOption } from "echarts";
import { useQuery } from "@tanstack/react-query";
import { api, type Individual, num } from "./api";
import { Button } from "./components/ui/button";

export const chartBlue = "#0963e9";

export function useData<T>(path: string | null, refetchInterval?: number) {
  return useQuery({ queryKey: [path], queryFn: () => api<T>(path!), enabled: path != null, refetchInterval });
}

export function Panel({ title, detail, action, children, className }: { title?: string; detail?: ReactNode; action?: ReactNode; children: ReactNode; className?: string }) {
  return <section className={className ? `panel ${className}` : "panel"}>{(title || action) && <header className="panel-head"><div>{title && <h2>{title}</h2>}{detail && <p>{detail}</p>}</div>{action}</header>}{children}</section>;
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="empty"><span><Inbox size={21}/></span><strong>{title}</strong>{children && <p>{children}</p>}</div>;
}

export function ErrorNote({ error }: { error: Error | null }) {
  return error && <div className="alert" role="alert"><AlertCircle size={18}/>{error.message}</div>;
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="field"><span>{label}</span>{children}</label>;
}

export function Badge({ children, tone = "neutral" }: { children: ReactNode; tone?: "neutral" | "success" | "amber" }) {
  return <span className={"badge "+tone}>{children}</span>;
}

export function External({ url, children }: { url: string | null | undefined; children: ReactNode }) {
  return url && /^https?:\/\//i.test(url) ? <a className="link" href={url} target="_blank" rel="noreferrer">{children}<ArrowUpRight size={13}/></a> : <>{children}</>;
}

export function Form({ submit, children, className = "form-grid" }: {
  submit: (values: FormData) => void | Promise<void>; children: ReactNode; className?: string;
}) {
  function handle(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void submit(new FormData(event.currentTarget));
  }
  return <form className={className} onSubmit={handle}>{children}</form>;
}

export function Chart({ option, label }: { option: EChartsOption; label: string }) {
  const container = useRef<HTMLDivElement>(null);
  const figure = useRef<HTMLElement>(null);
  const instance = useRef<ECharts|null>(null);
  const [error,setError]=useState<Error|null>(null);
  useEffect(() => {
    let cleanup: (() => void) | undefined;
    let cancelled = false;
    void import("echarts").then((echarts) => {
      if (cancelled || !container.current) return;
      const chart = echarts.init(container.current,undefined,{renderer:"svg"});
      instance.current=chart;
      chart.setOption(option);
      const observer = new ResizeObserver(() => chart.resize());
      observer.observe(container.current);
      cleanup = () => { observer.disconnect(); instance.current=null; chart.dispose(); };
    }).catch(failure=>{if(!cancelled) setError(failure as Error);});
    return () => { cancelled = true; cleanup?.(); };
  },[option]);

  async function exportChart(type:"svg"|"png") {
    if (!instance.current) return;
    let url:string|undefined;
    try {
      const svg=instance.current.renderToSVGString();
      url=URL.createObjectURL(new Blob([svg],{type:"image/svg+xml;charset=utf-8"}));
      const link=document.createElement("a");
      link.download=label+"."+type;
      if (type==="png") {
        const image=new Image();
        image.src=url;
        await image.decode();
        const canvas=document.createElement("canvas");
        canvas.width=image.width;
        canvas.height=image.height;
        const ctx=canvas.getContext("2d");
        if (!ctx) throw new Error("PNGの描画領域を初期化できません。");
        ctx.drawImage(image,0,0);
        link.href=canvas.toDataURL("image/png");
      } else link.href=url;
      link.click();
    } catch (failure) { setError(failure as Error); }
    finally { if (url) window.setTimeout(()=>URL.revokeObjectURL(url!),1000); }
  }

  return <figure ref={figure} className="chart-figure">
    <div className="actions chart-tools">
      <button type="button" className="button secondary small" onClick={()=>void exportChart("png")}><Download size={14}/>PNG</button>
      <button type="button" className="button secondary small" onClick={()=>void exportChart("svg")}><Download size={14}/>SVG</button>
      <button type="button" className="button secondary small" onClick={()=>void (
        document.fullscreenElement?document.exitFullscreen():figure.current?.requestFullscreen()
      )?.catch(failure=>setError(failure as Error))}><Maximize2 size={14}/>全画面</button>
    </div>
    <ErrorNote error={error}/>
    <div ref={container} className="chart" role="img" aria-label={label}/>
  </figure>;
}

export function Radar({ labels, values, maxima, label }: { labels: string[]; values: (number | null)[]; maxima: number[]; label: string }) {
  if (!labels.length || values.some(value => value == null)) return <Empty title="表示できる評価がありません">対象項目の評価を入力すると表示されます。</Empty>;
  return <Chart label={label} option={{
    color: [chartBlue],
    tooltip: { trigger: "item",renderMode:"richText",formatter:()=>[label,...labels.map((name,index)=>
      `${name}  ${num(values[index])} / ${maxima[index]}点（${num((values[index]??0)/maxima[index]*100)}%）`)].join("\n") },
    radar: { indicator: labels.map((name) => ({ name, max: 100 })), center: ["50%","51%"], radius: "58%",
      axisName: { color: "#455b78", fontSize: 11 }, splitArea: { areaStyle: { color: ["#eaf4ff","#f5f9ff"] } } },
    series: [{ type: "radar", data: [{ name: label, value: values.map((score,index)=>Math.round((score??0)/maxima[index]*10000)/100) }], areaStyle: { opacity: 0.21 }, lineStyle: { width: 2 } }],
  }}/>;
}

export function ResultTable({ people }: { people: (Individual & { teamName?: string })[] }) {
  const showTeam = people.some(person => person.teamName !== undefined);
  return <div className="table-wrap"><table><thead><tr>{showTeam && <th>チーム</th>}<th>学生</th><th>担当役職</th><th>チーム / 40</th><th>役職 / 40</th><th>個人 / 20</th><th>総合 / 100</th><th>評価</th></tr></thead>
    <tbody>{people.map(person => <tr key={person.studentId}>{showTeam && <td>{person.teamName}</td>}<td><strong>{person.name}</strong><small>{person.number}</small></td><td>{person.roles.join(" · ")}</td><td>{num(person.teamPoints)}</td>
      <td>{num(person.rolePoints)}</td><td>{num(person.individualPoints)}</td><td><strong>{num(person.total)}</strong></td><td>{person.rank ? <Badge tone="success">{person.rank}</Badge> : "—"}</td></tr>)}</tbody></table></div>;
}

export function ReportLinks({ href }: { href: (format: string) => string }) {
  return <div className="actions">{["pdf","xlsx","csv","json","png","svg","zip"].map(format => <Button asChild key={format} variant="outline"><a href={href(format)}><FileText size={16}/>{format === "xlsx" ? "Excel" : format.toUpperCase()}</a></Button>)}</div>;
}
