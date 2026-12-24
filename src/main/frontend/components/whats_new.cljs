(ns frontend.components.whats-new
  "Tính năng mới: one dialog listing the Logseq Local additions and how to open them."
  (:require [frontend.context.i18n :refer [t]]
            [frontend.state :as state]
            [frontend.storage :as storage]
            [io.factorhouse.hsx.core :as hsx]
            [logseq.shui.ui :as shui]
            [reitit.frontend.easy :as rfe]))

(def seen-key :ls-whats-new-seen)

(defn- go!
  [f]
  (shui/dialog-close!)
  (f))

(def ^:private features
  [{:icon "palette" :title-key :whats-new/appearance :desc-key :whats-new/appearance-desc
    :action-key :whats-new/open-settings :action #(state/open-settings! :appearance)}
   {:icon "layout-kanban" :title-key :whats-new/productivity :desc-key :whats-new/productivity-desc
    :action-key :whats-new/open :action #(rfe/push-state :productivity)}
   {:icon "file-text" :title-key :whats-new/document :desc-key :whats-new/document-desc}
   {:icon "info-square" :title-key :whats-new/blocks :desc-key :whats-new/blocks-desc}
   {:icon "template" :title-key :whats-new/templates :desc-key :whats-new/templates-desc}])

(hsx/defc whats-new
  []
  [:div.ls-whats-new
   [:h2 (t :whats-new/title)]
   [:p.ls-whats-new-intro (t :whats-new/intro)]
   (for [{:keys [icon title-key desc-key action-key action]} features]
     [:div.ls-whats-new-item {:key (name title-key)}
      [:div.ls-whats-new-icon (shui/tabler-icon icon {:size 18})]
      [:div.flex-1
       [:div.ls-whats-new-item-title (t title-key)]
       [:div.ls-whats-new-item-desc (t desc-key)]]
      (when action
        (shui/button {:size :sm :variant :outline :on-click #(go! action)} (t action-key)))])])

(defn open!
  []
  (storage/set seen-key true)
  (shui/dialog-open! whats-new {:class "w-auto md:max-w-2xl"}))

(defn maybe-show-first-run!
  []
  (when-not (storage/get seen-key)
    (js/setTimeout open! 2500)))
