(ns frontend.components.productivity
  "Productivity workspace: Today, Board, List, Calendar, Projects, Inbox, Review."
  (:require [clojure.string :as string]
            [frontend.context.i18n :refer [t]]
            [frontend.handler.notification :as notification]
            [frontend.handler.productivity :as prod]
            [frontend.handler.route :as route-handler]
            [io.factorhouse.hsx.core :as hsx]
            [logseq.shui.hooks :as hooks]
            [logseq.shui.ui :as shui]
            [promesa.core :as p]))

(defn- status-label
  [k]
  (case k
    :logseq.property/status.backlog (t :productivity/status-backlog)
    :logseq.property/status.todo (t :productivity/status-todo)
    :logseq.property/status.doing (t :productivity/status-doing)
    :logseq.property/status.in-review (t :productivity/status-in-review)
    :logseq.property/status.done (t :productivity/status-done)
    :logseq.property/status.canceled (t :productivity/status-canceled)))

(defn- priority-label
  [k]
  (case k
    :logseq.property/priority.urgent (t :productivity/priority-urgent)
    :logseq.property/priority.high (t :productivity/priority-high)
    :logseq.property/priority.medium (t :productivity/priority-medium)
    :logseq.property/priority.low (t :productivity/priority-low)))

(defn- fmt-deadline
  [ms]
  (let [d (js/Date. ms)]
    (str (.toLocaleDateString d)
         (when-not (and (zero? (.getHours d)) (zero? (.getMinutes d)))
           (str " " (.toLocaleTimeString d #js [] #js {:hour "2-digit" :minute "2-digit"}))))))

(defn- ms->input-date
  [ms]
  (let [d (js/Date. ms)
        pad #(.padStart (str %) 2 "0")]
    (str (.getFullYear d) "-" (pad (inc (.getMonth d))) "-" (pad (.getDate d)))))

(defn- exec!
  [promise reload!]
  (-> (p/do! promise (reload!))
      (p/catch (fn [e]
                 (js/console.error e)
                 (notification/show! (str (ex-message e)) :error)))))

;; ---------------------------------------------------------------------------
;; Task row

(defn- status-icon
  [k]
  (case k
    :logseq.property/status.backlog "circle-dashed"
    :logseq.property/status.todo "circle"
    :logseq.property/status.doing "circle-half-2"
    :logseq.property/status.in-review "eye"
    :logseq.property/status.done "circle-check"
    :logseq.property/status.canceled "circle-x"
    "circle"))

(defn- priority-class
  [k]
  (case k
    :logseq.property/priority.urgent "is-urgent"
    :logseq.property/priority.high "is-high"
    :logseq.property/priority.medium "is-medium"
    :logseq.property/priority.low "is-low"
    nil))

(defn- show-menu!
  "Dropdown of [label icon on-click] items anchored at the clicked chip."
  [^js e items]
  (shui/popup-show!
   (.-currentTarget e)
   (fn []
     (for [[label icon f] items]
       (shui/dropdown-menu-item
        {:key label
         :on-click (fn [] (shui/popup-hide!) (f))}
        [:span.flex.items-center.gap-2
         (when icon (shui/tabler-icon icon {:size 14}))
         label])))
   {:align :start :as-dropdown? true :dropdown-menu? true}))

(hsx/defc status-chip
  [task reload!]
  (let [status (prod/task-status task)]
    [:button.prod-chip
     {:title (t :productivity/group-status)
      :on-click (fn [e]
                  (show-menu! e (for [s prod/statuses]
                                  [(status-label s) (status-icon s)
                                   #(exec! (prod/set-status! (:block/uuid task) s) reload!)])))}
     (shui/tabler-icon (status-icon status) {:size 13})
     [:span (status-label status)]]))

(hsx/defc priority-chip
  [task reload!]
  (let [prio (prod/task-priority task)]
    [:button.prod-chip {:class (if prio (priority-class prio) "is-empty")
                        :title (t :productivity/group-priority)
                        :on-click (fn [e]
                                    (show-menu! e (concat
                                                   (for [s prod/priorities]
                                                     [(priority-label s) "flag"
                                                      #(exec! (prod/set-priority! (:block/uuid task) s) reload!)])
                                                   [[(t :productivity/priority-none) "flag-off"
                                                     #(exec! (prod/set-priority! (:block/uuid task) nil) reload!)]])))}
     (shui/tabler-icon "flag" {:size 13})
     (when prio [:span (priority-label prio)])]))

(hsx/defc due-chip
  [task reload!]
  (let [d (prod/task-deadline task)
        overdue? (and d (prod/open-task? task)
                      (< d (.getTime (prod/start-of-day (js/Date.)))))
        today (prod/start-of-day (js/Date.))
        move! (fn [date] #(exec! (prod/move-deadline-to-day! task (prod/day-int date)) reload!))]
    [:button.prod-chip {:class (cond overdue? "is-overdue" (nil? d) "is-empty")
                        :title (t :productivity/group-deadline)
                        :on-click (fn [e]
                                    (show-menu! e [[(t :productivity/today) "calendar-event" (move! today)]
                                                   [(t :productivity/due-tomorrow) "calendar-plus" (move! (prod/add-days today 1))]
                                                   [(t :productivity/due-next-week) "calendar-week" (move! (prod/add-days today 7))]]))}
     (shui/tabler-icon "calendar" {:size 13})
     (when d [:span (fmt-deadline d)])]))

(defn- open-task!
  [task]
  (route-handler/redirect-to-page! (:block/uuid task)))

(hsx/defc task-row
  [task reload! {:keys [draggable?]}]
  (let [done? (= :logseq.property/status.done (prod/task-status task))
        title (prod/task-title task)]
    [:div.prod-task
     {:key (str (:block/uuid task))
      :draggable (boolean draggable?)
      :on-drag-start (fn [e] (.setData (.-dataTransfer e) "text/plain" (str (:block/uuid task))))}
     [:button.prod-check
      {:class (when done? "is-done")
       :title (t :productivity/status-done)
       :on-click #(exec! (prod/set-status! (:block/uuid task)
                                           (if done? :logseq.property/status.todo :logseq.property/status.done))
                         reload!)}
      (when done? (shui/tabler-icon "check" {:size 12}))]
     [:a.prod-task-title {:class (when-not (prod/open-task? task) "is-closed")
                          :title title
                          :on-click #(open-task! task)}
      (if (string/blank? title) (t :productivity/untitled) title)]
     [:div.prod-chips
      (status-chip task reload!)
      (priority-chip task reload!)
      (due-chip task reload!)]]))

(hsx/defc empty-state
  [text]
  [:div.prod-empty text])

(hsx/defc task-section
  [title tasks reload!]
  [:div.prod-section
   [:div.prod-section-title [:span title] [:span.prod-count (count tasks)]]
   (if (seq tasks)
     (for [task tasks] (task-row task reload! {}))
     (empty-state (t :productivity/empty)))])

;; ---------------------------------------------------------------------------
;; Quick add

(hsx/defc quick-add-input
  [{:keys [placeholder on-submit]}]
  (let [[value set-value!] (hooks/use-state "")]
    [:div.prod-quick-add-wrap
     (shui/tabler-icon "plus" {:size 16})
     [:input.prod-quick-add
      {:placeholder placeholder
       :value value
       :on-change #(set-value! (.. % -target -value))
       :on-key-down (fn [e]
                      (when (and (= "Enter" (.-key e)) (not (string/blank? value)))
                        (.preventDefault e)
                        (p/do! (on-submit value) (set-value! ""))))}]
     [:span.prod-quick-add-hint (t :productivity/quick-add-hint)]]))

;; ---------------------------------------------------------------------------
;; Views

(hsx/defc today-view
  [tasks reload!]
  (let [{:keys [overdue today doing]} (prod/today-buckets tasks (js/Date.))]
    [:div.flex.flex-col.gap-4
     (quick-add-input {:placeholder (t :productivity/quick-add-placeholder)
                       :on-submit #(exec! (prod/<create-task! %) reload!)})
     (when (and (empty? overdue) (empty? today) (empty? doing))
       (empty-state (t :productivity/empty-hint)))
     (task-section (t :productivity/overdue) overdue reload!)
     (task-section (t :productivity/due-today) today reload!)
     (task-section (t :productivity/doing) doing reload!)]))

(hsx/defc board-view
  [tasks reload!]
  [:div.prod-board.flex.flex-row.gap-3.overflow-x-auto
   (for [s prod/statuses]
     (let [col (prod/sort-tasks (filter #(= s (prod/task-status %)) tasks))]
       [:div.prod-column.flex-1.rounded.p-2
        {:key (str s)
         :style {:min-width 220 :background "var(--ls-secondary-background-color)"}
         :on-drag-over #(.preventDefault %)
         :on-drop (fn [e]
                    (.preventDefault e)
                    (let [id (.getData (.-dataTransfer e) "text/plain")]
                      (when-not (string/blank? id)
                        (exec! (prod/set-status! (uuid id) s) reload!))))}
        [:div.font-medium.mb-2 (str (status-label s) " (" (count col) ")")]
        (for [task col]
          [:div.prod-card.mb-2.p-2.rounded.border.cursor-move
           {:key (str (:block/uuid task))
            :draggable true
            :on-drag-start (fn [e] (.setData (.-dataTransfer e) "text/plain" (str (:block/uuid task))))}
           [:a.block {:on-click #(open-task! task)} (prod/task-title task)]
           [:div.text-xs.opacity-70.flex.gap-2
            (when-let [prio (prod/task-priority task)] [:span (priority-label prio)])
            (when-let [d (prod/task-deadline task)] [:span (fmt-deadline d)])]])]))])

(defn- group-key
  [k task]
  (case k
    :project (or (some-> (first (prod/task-projects task)) :block/title) (t :productivity/no-project))
    :priority (if-let [prio (prod/task-priority task)] (priority-label prio) (t :productivity/priority-none))
    :status (status-label (prod/task-status task))
    :deadline (if-let [d (prod/task-deadline task)] (ms->input-date d) (t :productivity/no-deadline))))

(defn- group-label
  [k]
  (case k
    :project (t :productivity/group-project)
    :deadline (t :productivity/group-deadline)
    :priority (t :productivity/group-priority)
    :status (t :productivity/group-status)))

(defn- group-tasks
  [k tasks]
  (group-by #(group-key k %) tasks))

(hsx/defc list-view
  [tasks reload!]
  (let [[group-k set-group-k!] (hooks/use-state :project)
        [show-closed? set-show-closed!] (hooks/use-state false)
        [query set-query!] (hooks/use-state "")
        tasks' (cond->> tasks
                 (not show-closed?) (filter prod/open-task?)
                 (not (string/blank? query))
                 (filter #(string/includes? (string/lower-case (prod/task-title %)) (string/lower-case query))))
        groups (sort-by first (group-tasks group-k tasks'))]
    [:div
     [:div.flex.flex-row.gap-3.items-center.mb-3
      [:input.prod-input {:placeholder (t :productivity/filter-placeholder)
                                        :value query
                                        :on-change #(set-query! (.. % -target -value))}]
      [:button.prod-chip
       {:on-click (fn [e]
                    (show-menu! e (for [k [:project :deadline :priority :status]]
                                    [(group-label k) nil #(set-group-k! k)])))}
       (shui/tabler-icon "layout-list" {:size 13})
       [:span (str (t :productivity/group-by) " " (group-label group-k))]]
      [:button.prod-chip {:class (when show-closed? "is-active")
                          :on-click #(set-show-closed! (not show-closed?))}
       (shui/tabler-icon (if show-closed? "eye" "eye-off") {:size 13})
       [:span (t :productivity/show-closed)]]]
     (for [[k ts] groups]
       [:div {:key k} (task-section k (prod/sort-tasks ts) reload!)])]))

(hsx/defc calendar-view
  [tasks reload!]
  (let [[offset set-offset!] (hooks/use-state 0)
        now (js/Date.)
        first-day (js/Date. (.getFullYear now) (+ (.getMonth now) offset) 1)
        month (.getMonth first-day)
        ;; weeks start on Monday
        start (prod/add-days first-day (- (mod (+ 6 (.getDay first-day)) 7)))
        days (map #(prod/add-days start %) (range 42))
        by-day (group-by #(some-> (prod/task-deadline %) prod/ms->day-int) (filter prod/task-deadline tasks))
        today (prod/day-int now)]
    [:div
     [:div.flex.flex-row.items-center.gap-2.mb-2
      (shui/button {:size :sm :variant :ghost :on-click #(set-offset! (dec offset))} "<")
      [:div.font-medium (.toLocaleDateString first-day js/undefined #js {:month "long" :year "numeric"})]
      (shui/button {:size :sm :variant :ghost :on-click #(set-offset! (inc offset))} ">")
      (shui/button {:size :sm :variant :ghost :on-click #(set-offset! 0)} (t :productivity/today))]
     [:div.grid.gap-1 {:style {:grid-template-columns "repeat(7, minmax(0, 1fr))"}}
      (for [d days]
        (let [di (prod/day-int d)]
          [:div.prod-day.rounded.p-1.border
           {:key di
            :style {:min-height 80
                    :opacity (if (= month (.getMonth d)) 1 0.5)
                    :border-color (when (= di today) "var(--ls-link-text-color)")}
            :on-drag-over #(.preventDefault %)
            :on-drop (fn [e]
                       (.preventDefault e)
                       (let [id (.getData (.-dataTransfer e) "text/plain")]
                         (when-let [task (some #(when (= (str (:block/uuid %)) id) %) tasks)]
                           (exec! (prod/move-deadline-to-day! task di) reload!))))}
           [:div.text-xs.opacity-70 (.getDate d)]
           (for [task (get by-day di)]
             [:div.text-xs.truncate.rounded.px-1.mb-0.5.cursor-move
              {:key (str (:block/uuid task))
               :class (when-not (prod/open-task? task) "line-through opacity-60")
               :style {:background "var(--ls-tertiary-background-color)"}
               :draggable true
               :on-drag-start (fn [e] (.setData (.-dataTransfer e) "text/plain" (str (:block/uuid task))))
               :on-click #(open-task! task)}
              (prod/task-title task)])]))]]))

(hsx/defc progress-bar
  [percent]
  [:div.rounded.overflow-hidden {:style {:height 6 :background "var(--ls-tertiary-background-color)"}}
   [:div {:style {:width (str percent "%") :height "100%" :background "var(--ls-link-text-color)"}}]])

(hsx/defc gantt
  [stats]
  (let [rows (keep (fn [{:keys [project tasks]}]
                     (let [starts (keep :block/created-at tasks)
                           ends (keep prod/task-deadline tasks)]
                       (when (seq ends)
                         {:project project
                          :start (apply min (concat starts ends))
                          :end (apply max ends)})))
                   stats)]
    (when (seq rows)
      (let [lo (apply min (map :start rows))
            hi (apply max (map :end rows))
            span (max 1 (- hi lo))
            now-pct (* 100 (/ (- (.getTime (js/Date.)) lo) span))]
        [:div.prod-gantt.mt-4
         [:div.font-medium.mb-2 (t :productivity/timeline)]
         [:div.text-xs.opacity-70.flex.justify-between
          [:span (fmt-deadline lo)] [:span (fmt-deadline hi)]]
         (for [{:keys [project start end]} rows]
           [:div.flex.flex-row.items-center.gap-2.mb-1 {:key (:db/id project)}
            [:div.truncate.text-sm {:style {:width 160}} (:block/title project)]
            [:div.flex-1.relative {:style {:height 12}}
             (when (<= 0 now-pct 100)
               [:div.absolute {:style {:left (str now-pct "%") :top 0 :bottom 0 :width 1
                                       :background "red"}}])
             [:div.absolute.rounded
              {:style {:left (str (* 100 (/ (- start lo) span)) "%")
                       :width (str (max 1 (* 100 (/ (- end start) span))) "%")
                       :top 2 :bottom 2
                       :background "var(--ls-link-text-color)"}}]]])]))))

(hsx/defc habit-grid
  [tasks]
  (let [[history set-history!] (hooks/use-state nil)
        days 28
        today (prod/start-of-day (js/Date.))
        since (.getTime (prod/add-days today (- (dec days))))]
    (hooks/use-effect!
     (fn [] (p/let [h (prod/<done-history since)] (set-history! (prod/habit-grid h))) nil)
     [(count tasks)])
    (let [habits (filter :logseq.property.repeat/repeated? tasks)
          day-list (map #(prod/day-int (prod/add-days today (- %))) (reverse (range days)))]
      [:div.prod-habits.mt-4
       [:div.font-medium.mb-1 (t :productivity/habits)]
       [:div.text-xs.opacity-70.mb-2 (t :productivity/habits-desc)]
       (for [h habits]
         [:div.flex.flex-row.items-center.gap-2.mb-1 {:key (:db/id h)}
          [:a.truncate.text-sm {:style {:width 160} :on-click #(open-task! h)} (prod/task-title h)]
          [:div.flex.flex-row.gap-0.5
           (for [d day-list]
             [:div.rounded-sm {:key d
                               :title (str d)
                               :style {:width 12 :height 12
                                       :background (if (contains? (get history (:db/id h)) d)
                                                     "var(--ls-link-text-color)"
                                                     "var(--ls-tertiary-background-color)")}}])]])])))

(hsx/defc projects-view
  [tasks reload!]
  (let [stats (prod/project-stats tasks)
        labels {:title (t :productivity/report-title (.toLocaleDateString (js/Date.)))
                :done (t :productivity/report-done)
                :late (t :productivity/report-late)
                :next (t :productivity/report-next)}]
    [:div
     [:div.flex.flex-row.gap-2.mb-3
      (shui/button {:size :sm
                    :on-click #(exec! (p/do! (prod/<insert-week-report! tasks labels)
                                            (notification/show! (t :productivity/report-inserted) :success))
                                     reload!)}
                   (t :productivity/week-report))]
     (if (seq stats)
       (for [{:keys [project total done percent]} stats]
         [:div.mb-3 {:key (:db/id project)}
          [:div.flex.flex-row.justify-between.text-sm
           [:a {:on-click #(route-handler/redirect-to-page! (:block/uuid project))} (:block/title project)]
           [:span.opacity-70 (str done "/" total " · " percent "%")]]
          (progress-bar percent)])
       [:div.text-sm.opacity-60 (t :productivity/no-projects)])
     (gantt stats)
     (habit-grid tasks)]))

(hsx/defc inbox-item
  [block reload!]
  (let [[project set-project!] (hooks/use-state "")]
    [:div.prod-inbox-item.flex.flex-row.items-center.gap-2.py-1 {:key (str (:block/uuid block))}
     [:a.flex-1.truncate {:on-click #(route-handler/redirect-to-page! (:block/uuid block))}
      (prod/task-title block)]
     (shui/button {:size :sm :variant :outline
                   :on-click #(exec! (prod/<inbox->task! block) reload!)}
                  (t :productivity/inbox-to-task))
     [:input.prod-input
      {:style {:width 160}
       :placeholder (t :productivity/inbox-project-placeholder)
       :value project
       :on-change #(set-project! (.. % -target -value))
       :on-key-down (fn [e]
                      (when (= "Enter" (.-key e))
                        (exec! (prod/<inbox->project! block project) reload!)))}]
     (shui/button {:size :sm :variant :ghost
                   :on-click #(exec! (prod/<inbox-archive! block) reload!)}
                  (t :productivity/inbox-archive))]))

(def ^:private para-pages ["Projects" "Areas" "Resources" "Archive"])

(hsx/defc inbox-view
  [_tasks reload!]
  (let [[inbox set-inbox!] (hooks/use-state nil)
        [version set-version!] (hooks/use-state 0)
        reload-inbox! #(do (set-version! (inc version)) (reload!))]
    (hooks/use-effect!
     (fn [] (p/let [r (prod/<page-children prod/inbox-page-name)] (set-inbox! r)) nil)
     [version])
    [:div
     (quick-add-input {:placeholder (t :productivity/inbox-placeholder)
                       :on-submit #(exec! (prod/<capture-inbox! %) reload-inbox!)})
     [:div.font-medium.mb-2 (str (t :productivity/inbox) " (" (count (:blocks inbox)) ")")]
     (for [b (:blocks inbox)]
       (inbox-item b reload-inbox!))
     [:div.mt-6
      [:div.font-medium.mb-1 (t :productivity/para)]
      [:div.text-xs.opacity-70.mb-2 (t :productivity/para-desc)]
      [:div.flex.flex-row.gap-2
       (for [n para-pages]
         [:a.text-sm.underline {:key n :on-click #(route-handler/redirect-to-page! n)} n])
       (shui/button {:size :sm :variant :outline
                     :on-click #(exec! (prod/<create-para-pages! para-pages) reload-inbox!)}
                    (t :productivity/para-create))]]]))

(hsx/defc review-view
  [_tasks _reload!]
  (let [[on-this-day set-on-this-day!] (hooks/use-state nil)
        [stale set-stale!] (hooks/use-state nil)]
    (hooks/use-effect!
     (fn []
       (p/let [a (prod/<on-this-day (js/Date.))
               b (prod/<stale-pages (js/Date.))]
         (set-on-this-day! (reverse (sort-by :block/journal-day a)))
         (set-stale! b))
       nil)
     [])
    [:div
     [:div.font-medium.mb-1 (t :productivity/on-this-day)]
     (if (seq on-this-day)
       (for [pg on-this-day]
         [:div {:key (:db/id pg)}
          [:a {:on-click #(route-handler/redirect-to-page! (:block/uuid pg))} (:block/title pg)]])
       [:div.text-sm.opacity-60 (t :productivity/empty)])
     [:div.font-medium.mb-1.mt-4 (t :productivity/stale-pages)]
     (if (seq stale)
       (for [pg stale]
         [:div {:key (:db/id pg)}
          [:a {:on-click #(route-handler/redirect-to-page! (:block/uuid pg))} (:block/title pg)]
          [:span.text-xs.opacity-60.ml-2 (.toLocaleDateString (js/Date. (:block/updated-at pg)))]])
       [:div.text-sm.opacity-60 (t :productivity/empty)])]))

(hsx/defc dashboard-view
  [tasks reload!]
  (let [{:keys [overdue today doing]} (prod/today-buckets tasks (js/Date.))
        stats (remove #(= 100 (:percent %)) (prod/project-stats tasks))]
    [:div.grid.gap-4 {:style {:grid-template-columns "repeat(auto-fit, minmax(280px, 1fr))"}}
     [:div (task-section (t :productivity/overdue) (take 5 overdue) reload!)
      (task-section (t :productivity/due-today) (take 5 today) reload!)
      (task-section (t :productivity/doing) (take 5 doing) reload!)]
     [:div
      [:div.font-medium.mb-1 (t :productivity/active-projects)]
      (for [{:keys [project percent]} (take 8 stats)]
        [:div.mb-2 {:key (:db/id project)}
         [:div.text-sm.flex.justify-between [:span (:block/title project)] [:span (str percent "%")]]
         (progress-bar percent)])
      (habit-grid tasks)]]))

(def ^:private tabs
  [[:dashboard (fn [] (t :productivity/tab-dashboard)) dashboard-view]
   [:today (fn [] (t :productivity/tab-today)) today-view]
   [:board (fn [] (t :productivity/tab-board)) board-view]
   [:list (fn [] (t :productivity/tab-list)) list-view]
   [:calendar (fn [] (t :productivity/tab-calendar)) calendar-view]
   [:projects (fn [] (t :productivity/tab-projects)) projects-view]
   [:inbox (fn [] (t :productivity/tab-inbox)) inbox-view]
   [:review (fn [] (t :productivity/tab-review)) review-view]])

(hsx/defc productivity
  []
  (let [[tab set-tab!] (hooks/use-state :today)
        [tasks set-tasks!] (hooks/use-state nil)
        [version set-version!] (hooks/use-state 0)
        reload! #(set-version! (fn [v] (inc v)))]
    (hooks/use-effect!
     (fn [] (p/let [ts (prod/<tasks)] (set-tasks! (vec ts))) nil)
     [version])
    [:div.ls-productivity
     [:h1.title (t :productivity/title)]
     [:div.prod-tabs
      (for [[k label] tabs]
        (shui/button {:key (name k)
                      :size :sm
                      :variant (if (= k tab) :default :ghost)
                      :on-click #(set-tab! k)}
                     (label)))]
     (when tasks
       (let [view (some (fn [[k _ v]] (when (= k tab) v)) tabs)]
         (view tasks reload!)))]))
