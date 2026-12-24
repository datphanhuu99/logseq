(ns frontend.handler.productivity
  "Task, project, inbox and review helpers for the Productivity workspace.
   All data is stored with built-in task properties (status, priority,
   deadline), page refs (project) and plain blocks (inbox)."
  (:require [clojure.string :as string]
            [frontend.date :as date]
            [frontend.db.async :as db-async]
            [frontend.handler.db-based.property :as db-property-handler]
            [frontend.handler.common.page :as page-common-handler]
            [frontend.handler.editor :as editor-handler]
            [frontend.state :as state]
            [logseq.db :as ldb]
            [logseq.db.frontend.content :as db-content]
            [promesa.core :as p]))

(def day-ms (* 24 60 60 1000))

(def statuses
  [:logseq.property/status.backlog
   :logseq.property/status.todo
   :logseq.property/status.doing
   :logseq.property/status.in-review
   :logseq.property/status.done
   :logseq.property/status.canceled])

(def priorities
  [:logseq.property/priority.urgent
   :logseq.property/priority.high
   :logseq.property/priority.medium
   :logseq.property/priority.low])

(def closed-statuses #{:logseq.property/status.done :logseq.property/status.canceled})

(def inbox-page-name "Inbox")
(def archive-page-name "Archive")

;; ---------------------------------------------------------------------------
;; Dates

(defn start-of-day
  [^js d]
  (js/Date. (.getFullYear d) (.getMonth d) (.getDate d)))

(defn add-days
  [^js d n]
  (js/Date. (.getFullYear d) (.getMonth d) (+ (.getDate d) n)
            (.getHours d) (.getMinutes d)))

(defn day-int
  "yyyyMMdd int of a Date, same format as :block/journal-day."
  [^js d]
  (+ (* 10000 (.getFullYear d)) (* 100 (inc (.getMonth d))) (.getDate d)))

(defn ms->day-int
  [ms]
  (day-int (js/Date. ms)))

(defn day-int->date
  [n]
  (js/Date. (quot n 10000) (dec (mod (quot n 100) 100)) (mod n 100)))

;; ---------------------------------------------------------------------------
;; Quick add parsing

(def ^:private priority-words
  {"urgent" :logseq.property/priority.urgent
   "gap" :logseq.property/priority.urgent
   "gấp" :logseq.property/priority.urgent
   "high" :logseq.property/priority.high
   "cao" :logseq.property/priority.high
   "medium" :logseq.property/priority.medium
   "tb" :logseq.property/priority.medium
   "vua" :logseq.property/priority.medium
   "vừa" :logseq.property/priority.medium
   "low" :logseq.property/priority.low
   "thap" :logseq.property/priority.low
   "thấp" :logseq.property/priority.low
   "1" :logseq.property/priority.urgent
   "2" :logseq.property/priority.high
   "3" :logseq.property/priority.medium
   "4" :logseq.property/priority.low})

(def ^:private weekday-words
  ;; JS getDay: 0 = Sunday
  {"cn" 0 "sun" 0 "t2" 1 "mon" 1 "t3" 2 "tue" 2 "t4" 3 "wed" 3
   "t5" 4 "thu" 4 "t6" 5 "fri" 5 "t7" 6 "sat" 6})

(defn- day-offset-word
  [w]
  (case w
    ("nay" "today" "hn") 0
    ("mai" "tomorrow" "tmr") 1
    ("mốt" "mot" "kia") 2
    nil))

(defn- next-weekday
  [^js now wd]
  (let [diff (mod (- wd (.getDay now)) 7)]
    (add-days (start-of-day now) (if (zero? diff) 7 diff))))

(defn- parse-time
  "9h, 9h30, 14:15, 9am, 9pm -> [h m]"
  [w]
  (when-let [[_ h m ap] (re-matches #"(\d{1,2})(?:[h:](\d{2})?|(am|pm))" w)]
    (let [h (js/parseInt h 10)
          m (if m (js/parseInt m 10) 0)
          h (cond (and (= ap "pm") (< h 12)) (+ h 12)
                  (and (= ap "am") (= h 12)) 0
                  :else h)]
      (when (and (< h 24) (< m 60)) [h m]))))

(defn- parse-date
  [^js now w]
  (let [w (string/lower-case w)]
    (if-let [offset (day-offset-word w)]
      (add-days (start-of-day now) offset)
      (if-let [wd (get weekday-words w)]
        (next-weekday now wd)
        (when-let [[_ d m y] (re-matches #"(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?" w)]
          (let [y (cond (nil? y) (.getFullYear now)
                        (= 2 (count y)) (+ 2000 (js/parseInt y 10))
                        :else (js/parseInt y 10))
                d' (js/Date. y (dec (js/parseInt m 10)) (js/parseInt d 10))]
            (if (and (nil? y) (< (.getTime d') (.getTime (start-of-day now))))
              (js/Date. (inc y) (.getMonth d') (.getDate d'))
              d')))))))

(defn parse-quick-add
  "Parses a quick add line like \"Gọi khách mai 9h !cao #[[Dự án A]]\".
   Returns {:title :deadline (ms or nil) :priority (ident or nil) :projects [names]}."
  [text ^js now]
  (let [projects (atom [])
        text' (-> text
                  (string/replace #"#\[\[([^\]]+)\]\]" (fn [[_ p]] (swap! projects conj p) ""))
                  (string/replace #"(?:^|\s)#([^\s#]+)" (fn [[_ p]] (swap! projects conj p) " ")))
        words (remove string/blank? (string/split text' #"\s+"))
        result (reduce
                (fn [acc w]
                  (let [lw (string/lower-case w)]
                    (cond
                      (and (string/starts-with? w "!") (get priority-words (subs lw 1)))
                      (assoc acc :priority (get priority-words (subs lw 1)))

                      (and (nil? (:date acc)) (parse-date now w))
                      (cond-> (assoc acc :date (parse-date now w))
                        ;; "hôm nay", "ngày mai": the leading word belongs to the date
                        (contains? #{"hôm" "hom" "ngày" "ngay"} (some-> (peek (:words acc)) string/lower-case))
                        (update :words pop))

                      (and (nil? (:time acc)) (parse-time lw))
                      (assoc acc :time (parse-time lw))

                      :else (update acc :words conj w))))
                {:words []}
                words)
        {:keys [date time priority]} result
        date (or date (when time (start-of-day now)))
        deadline (when date
                   (let [[h m] (or time [0 0])]
                     (.getTime (js/Date. (.getFullYear date) (.getMonth date) (.getDate date) h m))))]
    {:title (string/join " " (:words result))
     :deadline deadline
     :priority priority
     :projects @projects}))

(defn quick-add->content
  [{:keys [title projects]}]
  (string/join " " (cons title (map #(str "[[" % "]]") projects))))

;; ---------------------------------------------------------------------------
;; Task classification (pure)

(defn task-status [task] (get-in task [:logseq.property/status :db/ident]))
(defn task-priority [task] (get-in task [:logseq.property/priority :db/ident]))
(defn task-deadline [task] (:logseq.property/deadline task))
(defn open-task? [task] (not (contains? closed-statuses (task-status task))))

(defn sort-tasks
  [tasks]
  (sort-by (juxt #(let [p (task-priority %)] (if p (.indexOf priorities p) 99))
                 #(or (task-deadline %) js/Number.MAX_SAFE_INTEGER))
           tasks))

(defn today-buckets
  "Splits open tasks into :overdue, :today, :doing for the given now.
   Open tasks with a past deadline stay in :overdue so unfinished work rolls
   over to the next day automatically."
  [tasks ^js now]
  (let [today (day-int now)
        open (filter open-task? tasks)
        deadline-day #(some-> (task-deadline %) ms->day-int)]
    {:overdue (sort-tasks (filter #(some-> (deadline-day %) (< today)) open))
     :today (sort-tasks (filter #(= today (deadline-day %)) open))
     :doing (sort-tasks (filter #(and (= :logseq.property/status.doing (task-status %))
                                      (let [d (deadline-day %)] (or (nil? d) (> d today))))
                                open))}))

(defn task-projects
  "Pages referenced by a task (excluding journals and built-ins/classes)."
  [task]
  (->> (:block/refs task)
       (filter :block/name)
       (remove :block/journal-day)
       (remove :logseq.property/built-in?)
       (remove #(contains? #{"task" "tag" "property"} (:block/name %)))
       (remove #(some (fn [tag] (contains? #{:logseq.class/Tag :logseq.class/Property} (:db/ident tag)))
                      (:block/tags %)))))

(defn project-stats
  "Returns [{:project page :total n :done n :percent n :tasks [...]} ...]."
  [tasks]
  (->> tasks
       (mapcat (fn [t] (map (fn [p] [p t]) (task-projects t))))
       (group-by (comp :db/id first))
       (map (fn [[_ pairs]]
              (let [ts (map second pairs)
                    done (count (filter #(= :logseq.property/status.done (task-status %)) ts))
                    total (count (remove #(= :logseq.property/status.canceled (task-status %)) ts))]
                {:project (ffirst pairs)
                 :tasks ts
                 :total total
                 :done done
                 :percent (if (pos? total) (js/Math.round (* 100 (/ done total))) 0)})))
       (sort-by (juxt #(= 100 (:percent %)) #(string/lower-case (:block/title (:project %)))))))

(defn task-title
  "Display title with id refs replaced by page titles."
  [task]
  (-> (or (db-content/id-ref->title-ref (:block/title task) (:block/refs task)
                                        {:replace-block-id? true})
          "")
      (string/replace #"\[\[|\]\]" "")))

(defn week-report
  "Pure weekly report data for tasks and now."
  [tasks ^js now]
  (let [now-ms (.getTime now)
        week-ago (- now-ms (* 7 day-ms))
        next-week (+ (.getTime (start-of-day now)) (* 8 day-ms))]
    {:done (filter #(and (= :logseq.property/status.done (task-status %))
                         (>= (or (:block/updated-at %) 0) week-ago))
                   tasks)
     :late (filter #(and (open-task? %) (some-> (task-deadline %) (< (.getTime (start-of-day now)))))
                   tasks)
     :next (sort-by task-deadline
                    (filter #(and (open-task? %)
                                  (some-> (task-deadline %)
                                          (as-> d (and (>= d (.getTime (start-of-day now))) (< d next-week)))))
                            tasks))}))

(defn habit-grid
  "history: [{:block-id id :created-at ms}] for status=done changes.
   Returns {block-id #{day-int ...}}."
  [history]
  (reduce (fn [m {:keys [block-id created-at]}]
            (update m block-id (fnil conj #{}) (ms->day-int created-at)))
          {}
          history))

;; ---------------------------------------------------------------------------
;; DB reads

(def ^:private task-pull
  [:db/id :block/uuid :block/title :block/created-at :block/updated-at
   :logseq.property/deadline :logseq.property.repeat/repeated?
   {:logseq.property/status [:db/ident]}
   {:logseq.property/priority [:db/ident]}
   {:block/page [:db/id :block/uuid :block/title :block/journal-day]}
   {:block/refs [:db/id :block/uuid :block/title :block/name :block/journal-day
                 :logseq.property/built-in? {:block/tags [:db/ident]}]}])

(defn <tasks
  []
  (db-async/<q (state/get-current-repo) {:transact-db? false}
               [:find [(list 'pull '?b task-pull) '...]
                :where ['?b :logseq.property/status]]))

(defn <done-history
  "Status=done history entries since since-ms, for repeated tasks."
  [since-ms]
  (p/let [rows (db-async/<q (state/get-current-repo) {:transact-db? false}
                            '[:find ?b ?t
                              :in $ ?since
                              :where
                              [?h :logseq.property.history/property ?p]
                              [?p :db/ident :logseq.property/status]
                              [?h :logseq.property.history/ref-value ?v]
                              [?v :db/ident :logseq.property/status.done]
                              [?h :logseq.property.history/block ?b]
                              [?b :logseq.property.repeat/repeated? true]
                              [?h :block/created-at ?t]
                              [(>= ?t ?since)]]
                            since-ms)]
    (map (fn [[b t]] {:block-id b :created-at t}) rows)))

(defn <page-children
  "Direct children blocks of a page by name, or nil when the page does not exist.
   Blocks that already became tasks are left out."
  [page-name]
  (p/let [result (db-async/<get-block-with-children (state/get-current-repo) page-name)
          page (editor-handler/worker-block-with-children result)]
    (when (:block/uuid page)
      {:page page
       :blocks (->> (editor-handler/worker-children page)
                    (ldb/sort-by-order)
                    (remove :logseq.property/status)
                    (remove #(string/blank? (:block/title %))))})))

(defn <on-this-day
  "Journal pages with the same month/day in previous years."
  [^js now]
  (let [md (mod (day-int now) 10000)]
    (db-async/<q (state/get-current-repo) {:transact-db? false}
                 '[:find [(pull ?p [:db/id :block/uuid :block/title :block/journal-day]) ...]
                   :in $ ?md ?today
                   :where
                   [?p :block/journal-day ?d]
                   [(< ?d ?today)]
                   [(mod ?d 10000) ?m]
                   [(= ?m ?md)]]
                 md (day-int now))))

(defn <stale-pages
  "Non-journal user pages not updated for 90+ days, oldest first (max 10)."
  [^js now]
  (p/let [pages (db-async/<q (state/get-current-repo) {:transact-db? false}
                             '[:find [(pull ?p [:db/id :block/uuid :block/title :block/updated-at]) ...]
                               :in $ ?before
                               :where
                               [?p :block/name]
                               [?p :block/updated-at ?u]
                               [(< ?u ?before)]
                               [(missing? $ ?p :block/journal-day)]
                               [(missing? $ ?p :logseq.property/built-in?)]
                               [(missing? $ ?p :db/ident)]]
                             (- (.getTime now) (* 90 day-ms)))]
    (take 10 (sort-by :block/updated-at pages))))

;; ---------------------------------------------------------------------------
;; Writes

(defn set-status!
  [task-uuid status]
  (db-property-handler/set-block-property! task-uuid :logseq.property/status status))

(defn set-priority!
  [task-uuid priority]
  (if priority
    (db-property-handler/set-block-property! task-uuid :logseq.property/priority priority)
    (db-property-handler/remove-block-property! task-uuid :logseq.property/priority)))

(defn set-deadline!
  [task-uuid ms]
  (db-property-handler/set-block-property! task-uuid :logseq.property/deadline ms))

(defn move-deadline-to-day!
  "Moves a task deadline to day-int, keeping its time of day."
  [task day]
  (let [old (some-> (task-deadline task) (js/Date.))
        d (day-int->date day)
        ms (.getTime (js/Date. (.getFullYear d) (.getMonth d) (.getDate d)
                               (if old (.getHours old) 0) (if old (.getMinutes old) 0)))]
    (set-deadline! (:block/uuid task) ms)))

(defn- <today-page
  []
  (db-async/<get-journal-page-by-day (state/get-current-repo) (date/today-journal-day)))

(defn- <ensure-page-uuid
  [page-name]
  (p/let [page (db-async/<get-block (state/get-current-repo) page-name {:children? false})]
    (if page
      (:block/uuid page)
      (p/let [page (page-common-handler/<create! page-name {:redirect? false :edit? false})]
        (:block/uuid page)))))

(defn <insert-block!
  [page-uuid content]
  (editor-handler/api-insert-new-block! content {:page page-uuid
                                                 :end? true
                                                 :edit-block? false}))

(defn <create-task!
  "Creates a task in today's journal from a quick add line."
  [text]
  (let [{:keys [deadline priority] :as parsed} (parse-quick-add text (js/Date.))]
    (when-not (string/blank? (:title parsed))
      (p/let [page (<today-page)
              _ (when-not page (throw (ex-info "Today's journal page doesn't exist" {})))
              block (<insert-block! (:block/uuid page) (quick-add->content parsed))
              id (:block/uuid block)]
        (db-property-handler/set-block-properties!
         id
         (cond-> {:logseq.property/status :logseq.property/status.todo}
           priority (assoc :logseq.property/priority priority)
           deadline (assoc :logseq.property/deadline deadline)))
        block))))

(defn <capture-inbox!
  [text]
  (when-not (string/blank? text)
    (p/let [page-uuid (<ensure-page-uuid inbox-page-name)]
      (<insert-block! page-uuid (string/trim text)))))

(defn <inbox->task!
  [block]
  (set-status! (:block/uuid block) :logseq.property/status.todo))

(defn <inbox-archive!
  [block]
  (p/let [archive-uuid (<ensure-page-uuid archive-page-name)
          archive (db-async/<get-block (state/get-current-repo) archive-uuid {:children? false})]
    (editor-handler/move-blocks! [block] archive {:sibling? false})))

(defn <inbox->project!
  "Moves an inbox block under the project page."
  [block project-name]
  (when-not (string/blank? project-name)
    (p/let [page-uuid (<ensure-page-uuid (string/trim project-name))
            page (db-async/<get-block (state/get-current-repo) page-uuid {:children? false})]
      (editor-handler/move-blocks! [block] page {:sibling? false}))))

(defn report->content
  [{:keys [done late next]} labels]
  (let [line (fn [t] (str "  - " (task-title t)))]
    (string/join "\n"
                 (concat [(:title labels)]
                         [(str "- " (:done labels) " (" (count done) ")")] (map line done)
                         [(str "- " (:late labels) " (" (count late) ")")] (map line late)
                         [(str "- " (:next labels) " (" (count next) ")")] (map line next)))))

(defn <insert-week-report!
  [tasks labels]
  (p/let [page (<today-page)
          _ (when-not page (throw (ex-info "Today's journal page doesn't exist" {})))]
    (<insert-block! (:block/uuid page) (report->content (week-report tasks (js/Date.)) labels))))

(defn <create-para-pages!
  "Creates PARA pages (Projects, Areas, Resources, Archive) when missing."
  [names]
  (p/all (map <ensure-page-uuid names)))
