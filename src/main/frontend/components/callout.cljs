(ns frontend.components.callout
  "GitHub / Obsidian style callouts: a quote whose first line is `[!type] Title`."
  (:require [clojure.string :as string]))

(def kind->icon
  {"note" "pencil"
   "info" "info-circle"
   "tip" "bulb"
   "success" "circle-check"
   "question" "help-circle"
   "warning" "alert-triangle"
   "danger" "flame"
   "bug" "bug"
   "example" "list"
   "quote" "quote"
   "abstract" "clipboard-text"
   "todo" "checkbox"
   "columns" "columns"})

(def ^:private aliases
  {"important" "info"
   "hint" "tip"
   "check" "success"
   "done" "success"
   "help" "question"
   "faq" "question"
   "caution" "warning"
   "attention" "warning"
   "error" "danger"
   "failure" "danger"
   "fail" "danger"
   "missing" "danger"
   "cite" "quote"
   "summary" "abstract"
   "tldr" "abstract"})

(defn kind
  "Canonical callout kind used for styling, unknown types fall back to note."
  [type]
  (let [type (string/lower-case type)
        type (get aliases type type)]
    (if (contains? kind->icon type) type "note")))

(defn- break-line?
  [inline]
  (contains? #{"Break_Line" "Hard_Break_Line"} (first inline)))

(defn parse
  "Given the elements of a mldoc [\"Quote\" elements] node, returns
  {:type :fold :title [inlines] :body [elements]} when it is a callout."
  [elements]
  (let [[first-el & rest-els] elements]
    (when (and (vector? first-el) (= "Paragraph" (first first-el)))
      (let [[i0 & more] (second first-el)]
        (when (and (vector? i0) (= "Plain" (first i0)) (string? (second i0)))
          (when-let [[_ type fold title] (re-find #"^\s*\[!([A-Za-z][\w-]*)\]([+-]?)[ \t]*(.*)" (second i0))]
            (let [[title-rest body-inlines] (split-with (complement break-line?) more)
                  body-inlines (vec (rest body-inlines))]
              {:type (string/lower-case type)
               :fold (when-not (string/blank? fold) fold)
               :title (cond-> []
                        (not (string/blank? title)) (conj ["Plain" title])
                        true (into title-rest))
               :body (cond-> []
                       (seq body-inlines) (conj ["Paragraph" body-inlines])
                       true (into rest-els))})))))))

(defn default-title
  [type]
  (string/capitalize type))

(defn split-columns
  "Columns are separated by a blank `>` line. mldoc keeps them in one
  paragraph joined by two break lines, so split on that as well as on
  separate elements."
  [elements]
  (vec
   (mapcat
    (fn [el]
      (if (and (vector? el) (= "Paragraph" (first el)))
        (->> (partition-by break-line? (second el))
             (reduce (fn [acc part]
                       (if (break-line? (first part))
                         (if (>= (count part) 2) (conj acc []) (update acc (dec (count acc)) into part))
                         (update acc (dec (count acc)) into part)))
                     [[]])
             (remove empty?)
             (map (fn [inlines] ["Paragraph" (vec inlines)])))
        [el]))
    elements)))

(defn enter-action
  "What Enter should do while editing a callout block (content starts with
  `> [!type]`) with the cursor at the end of a line:
  - {:insert \"\\n> \"} on a quoted line: continue the callout body
  - {:value v :pos p} on an empty `>` line: drop that line and leave the callout
  - nil otherwise (normal Enter)."
  [value pos]
  (when (and (string? value)
             (re-find #"^\s*>\s*\[![A-Za-z]" value)
             (or (= pos (count value)) (= \newline (nth value pos nil))))
    (let [line-start (inc (.lastIndexOf value "\n" (dec pos)))
          line (subs value line-start pos)
          next-end (let [i (.indexOf value "\n" (inc pos))] (if (neg? i) (count value) i))
          next-line (when (< pos (count value)) (subs value (inc pos) next-end))
          columns? (re-find #"^\s*>\s*\[!columns\]" value)]
      (cond
        (and next-line (re-matches #"\s*>\s*" next-line) (not (re-matches #"\s*>\s*" line)))
        {:move-to next-end}

        (and columns? (pos? line-start) (re-matches #"\s*>\s*" line))
        {:insert "\n> "}

        (and (pos? line-start) (re-matches #"\s*>\s*" line))
        {:value (str (subs value 0 (dec line-start)) (subs value pos))
         :pos (dec line-start)}

        (string/starts-with? (string/triml line) ">")
        {:insert "\n> "}))))

(defn stray-quote-marker?
  "A lone `>` paragraph, left behind by an empty trailing callout line."
  [el]
  (and (vector? el)
       (= "Paragraph" (first el))
       (let [inlines (remove break-line? (second el))]
         (and (= 1 (count inlines))
              (= "Plain" (ffirst inlines))
              (boolean (re-matches #"\s*>\s*" (second (first inlines))))))))
