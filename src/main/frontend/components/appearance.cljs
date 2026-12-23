(ns frontend.components.appearance
  "Settings > Appearance panel for the opt-in appearance customization"
  (:require [cljs.reader :as reader]
            [frontend.context.i18n :refer [t]]
            [frontend.handler.appearance :as appearance]
            [frontend.ui :as ui]
            [frontend.util :as util]
            [io.factorhouse.hsx.core :as hsx]
            [logseq.shui.hooks :as hooks]
            [logseq.shui.ui :as shui]))

(defn- row
  [label control]
  [:div.it.sm:grid.sm:grid-cols-3.sm:gap-4.sm:items-center
   [:label.block.text-sm.font-medium.leading-5.opacity-70 label]
   [:div.mt-1.sm:mt-0.sm:col-span-2 control]])

(defn- select-row
  [prefs k label options]
  (row label
       [:select.form-select.is-small
        {:value (pr-str (get prefs k))
         :on-change (fn [e] (appearance/set-pref! k (reader/read-string (util/evalue e))))}
        (for [[v text] options]
          [:option {:key (pr-str v) :value (pr-str v)} text])]))

(def ^:private accent-label-keys
  {:graphite {:title-key :settings.appearance/accent-graphite}
   :blue {:title-key :settings.appearance/accent-blue}
   :green {:title-key :settings.appearance/accent-green}
   :orange {:title-key :settings.appearance/accent-orange}
   :red {:title-key :settings.appearance/accent-red}
   :violet {:title-key :settings.appearance/accent-violet}})

(defn- accent-row
  [prefs]
  (row (t :settings.appearance/accent)
       [:div.flex.items-center.gap-3
        (for [[k [light _dark]] appearance/accents
              :let [active? (= k (:accent prefs))]]
          [:span {:key (name k)}
           (ui/tooltip
           (shui/button
            {:class "w-6 h-6 px-0 !rounded-full"
             :variant :text
             :style {:background-color (str "hsl(" light ")")
                     :outline-offset "2px"
                     :outline (if active? "2px solid var(--lsq-fg, currentColor)" "none")}
             :on-click #(appearance/set-pref! :accent k)}
            "")
           (t (get-in accent-label-keys [k :title-key])))])]))

(hsx/defc settings-appearance
  []
  (let [prefs (hooks/use-atom-value appearance/*prefs)
        default-label (t :settings.appearance/default)]
    [:div.panel-wrap.is-appearance
     (select-row prefs :theme (t :settings.appearance/theme)
                 [[:default default-label]
                  [:mono (t :settings.appearance/theme-mono)]])
     (when (= :mono (:theme prefs)) (accent-row prefs))
     (select-row prefs :ui-font (t :settings.appearance/ui-font)
                 [[:default default-label] [:inter "Inter"] [:geist "Geist"]
                  [:system (t :settings.appearance/font-system)]])
     (select-row prefs :content-font (t :settings.appearance/content-font)
                 [[:default default-label] [:serif (t :settings.appearance/font-serif)]])
     (select-row prefs :font-size (t :settings.appearance/font-size)
                 (into [[:default default-label]] (map (fn [n] [n (str n " px")]) [14 15 16 17 18 20])))
     (select-row prefs :page-width (t :settings.appearance/page-width)
                 [[:default default-label]
                  [:narrow (t :settings.appearance/width-narrow)]
                  [:wide (t :settings.appearance/width-wide)]
                  [:full (t :settings.appearance/width-full)]])
     (select-row prefs :density (t :settings.appearance/density)
                 [[:default default-label]
                  [:compact (t :settings.appearance/density-compact)]
                  [:spacious (t :settings.appearance/density-spacious)]])
     (select-row prefs :radius (t :settings.appearance/radius)
                 [[:default default-label]
                  [:none (t :settings.appearance/radius-none)]
                  [:small (t :settings.appearance/radius-small)]
                  [:large (t :settings.appearance/radius-large)]])
     (row (t :settings.appearance/hide-bullets)
          (ui/toggle (:hide-bullets? prefs)
                     #(appearance/set-pref! :hide-bullets? (not (:hide-bullets? prefs)))
                     true))
     (row ""
          (shui/button {:size :sm :variant :outline :on-click appearance/reset-prefs!}
                       (t :settings.appearance/reset)))]))
