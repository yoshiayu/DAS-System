package com.das.report;

import java.util.*;
import org.springframework.web.util.HtmlUtils;

final class ScoreChart {
    private ScoreChart() {}

    static String bars(List<List<Object>> rows) {
        int height=61+rows.size()*34;
        var svg=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='800' height='")
            .append(height).append("' viewBox='0 0 800 ").append(height).append("' role='img'>")
            .append("<title>学生別総合得点（100点満点）</title><rect width='100%' height='100%' fill='#fff'/>")
            .append("<g font-family='Noto Sans CJK JP, Hiragino Sans, sans-serif' fill='#182631'>")
            .append("<text x='16' y='29' font-size='19' font-weight='bold'>学生別総合得点（100点満点）</text>");
        for (int i=0;i<rows.size();i++) {
            var row=rows.get(i);
            int y=46+i*34;
            double score=((Number)row.get(8)).doubleValue();
            svg.append("<text x='16' y='").append(y+13).append("' font-size='13'>")
                .append(HtmlUtils.htmlEscape(row.get(3).toString())).append("</text>")
                .append("<rect x='220' y='").append(y).append("' width='490' height='14' rx='3' fill='#eaf1f5'/>")
                .append("<rect x='220' y='").append(y).append("' width='").append(score*4.9)
                .append("' height='14' rx='3' fill='#246d63'/>")
                .append("<text x='724' y='").append(y+13).append("' font-size='13'>").append(row.get(8)).append(" 点</text>");
        }
        return svg.append("</g></svg>").toString();
    }

    static String radar(List<Double> scores) {
        return radar(List.of("チーム","役職","個人開発"),scores);
    }

    static String radar(List<String> labels,List<Double> values) {
        final int centerX=280,centerY=115,radius=62;
        var svg=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='560' height='226' viewBox='0 0 560 226'>")
            .append("<title>評価区分別レーダー（達成率）</title><g stroke='#c7ddd5' fill='none'>");
        for(int level=1;level<=5;level++) svg.append("<polygon points='")
            .append(polygon(Collections.nCopies(labels.size(),level/5.0),centerX,centerY,radius)).append("'/>");
        svg.append("</g><polygon fill='#246d63' fill-opacity='.3' stroke='#246d63' stroke-width='2' points='")
            .append(polygon(values,centerX,centerY,radius)).append("'/>");
        for(int i=0;i<labels.size();i++) {
            double angle=angle(i,labels.size());
            long x=Math.round(centerX+85*Math.cos(angle)),y=Math.round(centerY+85*Math.sin(angle));
            var label=labels.get(i);
            if (label.length()>15) label=label.substring(0,15)+"…";
            String align=Math.cos(angle)>.2?"start":Math.cos(angle)<-.2?"end":"middle";
            svg.append("<text x='").append(x).append("' y='").append(y).append("' text-anchor='").append(align)
                .append("' font-size='11' fill='#182631'>").append(HtmlUtils.htmlEscape(label)).append(" ")
                .append(Math.round(values.get(i)*100)).append("%</text>");
        }
        return svg.append("</svg>").toString();
    }

    private static String polygon(List<Double> values,int centerX,int centerY,int radius) {
        var points=new StringJoiner(" ");
        for(int i=0;i<values.size();i++) {
            double angle=angle(i,values.size());
            var value=values.get(i);
            points.add(Math.round(centerX+radius*Math.cos(angle)*value)+","+Math.round(centerY+radius*Math.sin(angle)*value));
        }
        return points.toString();
    }

    private static double angle(int axis,int count) {
        return -Math.PI/2+2*Math.PI*axis/count;
    }
}
